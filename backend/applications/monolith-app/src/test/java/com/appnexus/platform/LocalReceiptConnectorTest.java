package com.appnexus.platform;

import com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery;
import com.appnexus.contracts.data.TransactionalBusinessEvents.Type;
import com.appnexus.platform.eventing.outbound.SignedReceiptConsumer;
import com.appnexus.platform.security.AuthorityEventWorker;
import com.appnexus.platform.security.ReliableEvents;
import com.appnexus.platform.security.ScheduledObjectOperations;
import com.appnexus.platform.tenant.TenantDirectory;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/** 用真实本地装配及独立进程接收端检查机器操作、跨实例状态、撤权与消费回执。 */
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.events.worker.enabled=false","app.receipt.connector.enabled=true"})
@ActiveProfiles("local")
class LocalReceiptConnectorTest extends DatabaseTestSupport {
    private static final UUID TENANT=UUID.randomUUID();
    private static final Path HOME;
    private static final int PORT;
    static {
        try(var socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
            PORT=socket.getLocalPort();
            HOME=Files.createTempDirectory("receipt-qa-");
            byte[] secret=new byte[32];
            new java.security.SecureRandom().nextBytes(secret);
            Files.write(HOME.resolve("credential"),secret);
            java.util.Arrays.fill(secret,(byte)0);
        }catch(Exception error){throw new ExceptionInInitializerError(error);}
    }
    @DynamicPropertySource static void connectorProperties(DynamicPropertyRegistry properties){
        properties.add("app.receipt.connector.tenant",TENANT::toString);
        properties.add("app.receipt.connector.port",()->PORT);
        properties.add("app.receipt.connector.credential",()->HOME.resolve("credential").toString());
        properties.add("app.receipt.connector.state",HOME::toString);
    }
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired com.appnexus.platform.persistence.platformscope.MyBatisPlatformAdministration administration;
    @org.springframework.boot.test.web.server.LocalServerPort int backendPort;
    @Autowired SignedReceiptConsumer sender;
    @Autowired ReliableEvents events;
    @Autowired ScheduledObjectOperations operations;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired List<com.appnexus.contracts.data.TransactionalBusinessEvents.Consumer> handlers;
    @Autowired org.springframework.beans.factory.ObjectProvider<com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations> checks;
    @Autowired org.springframework.beans.factory.ObjectProvider<TenantDirectory> directory;

    /** 启动独立接收端，不向进程参数传递密钥或业务记录。 */
    private Process receiver() throws Exception{
        Path root=Path.of("").toAbsolutePath();
        while(root!=null&&!Files.isRegularFile(root.resolve("scripts/receipt-loopback.py")))root=root.getParent();
        if(root==null)throw new IllegalStateException("未找到本机接收端");
        var process=new ProcessBuilder("python",root.resolve("scripts/receipt-loopback.py").toString(),
                "--tenant",TENANT.toString(),"--credential",HOME.resolve("credential").toString(),
                "--state",HOME.toString(),"--port",Integer.toString(PORT)).start();
        for(int i=0;i<100&&process.isAlive();i++){
            try(var socket=new Socket("127.0.0.1",PORT)){return process;}
            catch(java.io.IOException unavailable){Thread.sleep(50);}
        }
        process.destroyForcibly();
        throw new IllegalStateException("独立回执端未就绪");
    }

    /** 通过平台原订阅入口验收系统操作与独立回环实例，临时会话不放入命令行。 */
    @Test void subscriptionMetadataIsRestricted() throws Exception{
        administration.initializeAdministrator("admin-test");
        var admin=jdbc.queryForObject("SELECT BIN_TO_UUID(id) FROM identity_account WHERE username='admin-test'",String.class);
        var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/bff/platform/event-subscriptions");
        var result=mvc.perform(request.with(authenticated(admin,0))).andExpect(
                org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("ISOLATED_RECEIPT_HMAC_SHA256_V1")
                .doesNotContain(HOME.toString(),"127.0.0.1","X-Signature");
        String script=System.getProperty("inbound.approval.browser.script");
        if(script==null)return;
        var log=Files.createTempFile("receipt-connector-browser-",".log");
        var browser=new ProcessBuilder("python",script,"connector").redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try{
            try(var input=new java.io.PrintWriter(browser.getOutputStream(),false,StandardCharsets.UTF_8)){
                input.println(backendPort);input.println();input.println();
                input.println(result.getRequest().getCookies()[0].getValue());
            }
            assertThat(browser.waitFor(120,java.util.concurrent.TimeUnit.SECONDS)).as("浏览器日志 %s",log).isTrue();
            assertThat(browser.exitValue()).as("浏览器日志 %s",log).isZero();
        }finally{if(browser.isAlive())browser.destroyForcibly();}
    }

    @Test void durableReceiptAndRevocation() throws Exception{
        jdbc.update("INSERT INTO platform_tenant(id,name) VALUES(UUID_TO_BIN(?),?)",TENANT.toString(),"回环-"+TENANT);
        var secondary=new ReceiptConnectorConfiguration().receiptConnector(TENANT,PORT,1500,
                HOME.resolve("credential"),HOME,checks,directory);
        var subject=UUID.randomUUID();
        var type=Type.INBOUND_RECEIPT_POSTED;
        var receiver=receiver();
        try{
            var id=new TransactionTemplate(manager).execute(tx->events.publish(TENANT,type,subject));
            var event=new Delivery(id,TENANT,type,subject);
            var worker=new AuthorityEventWorker(events,operations,true,handlers);
            worker.process();
            var ack=HOME.resolve(TENANT.toString()).resolve("ack-"+id);
            assertThat(ack).exists();
            var first=Files.getLastModifiedTime(ack);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_event_consumption WHERE tenant_id=UUID_TO_BIN(?) AND event_id=UUID_TO_BIN(?) AND consumer=?",
                    Integer.class,TENANT.toString(),id.toString(),sender.consumerId())).isOne();
            receiver.destroyForcibly().waitFor();
            receiver=receiver();
            Thread.sleep(250);
            assertThat(secondary.reconcile(event)).isTrue();
            assertThat(Files.getLastModifiedTime(ack)).isEqualTo(first);
            // 构造发送进程丢失确认后的持久状态，另一个实例必须先核对同一事件。
            Files.writeString(HOME.resolve(TENANT+".receipt-v1"),"0:"+id);
            assertThat(sender.connector().reconciliationRequired()).isTrue();
            assertThatThrownBy(()->secondary.consume(new Delivery(UUID.randomUUID(),TENANT,type,subject)))
                    .isInstanceOf(IllegalStateException.class);
            assertThat(secondary.reconcile(event)).isTrue();
            assertThat(sender.connector().reconciliationRequired()).isFalse();
            Thread.sleep(250);
            jdbc.update("UPDATE platform_tenant SET enabled=FALSE WHERE id=UUID_TO_BIN(?)",TENANT.toString());
            assertThatThrownBy(()->sender.consume(event)).isInstanceOf(SecurityException.class);
            assertThatThrownBy(()->secondary.consume(new Delivery(id,UUID.randomUUID(),type,subject)))
                    .isInstanceOf(SecurityException.class);
        }finally{
            receiver.destroyForcibly().waitFor();
            Files.deleteIfExists(HOME.resolve("credential"));
        }
    }
}
