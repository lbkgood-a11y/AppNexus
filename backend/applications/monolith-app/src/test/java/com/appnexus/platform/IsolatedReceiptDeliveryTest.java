package com.appnexus.platform;

import com.appnexus.contracts.data.TransactionalBusinessEvents;
import com.appnexus.platform.eventing.outbound.SignedReceiptConsumer;
import com.appnexus.platform.security.AuthorityEventWorker;
import com.appnexus.platform.security.ReliableEvents;
import com.appnexus.platform.security.ScheduledObjectOperations;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.assertThat;

/** 测试专用连接实例。真实 Outbox 和调度授权，回环对端不读租户单据且不向外部系统发送。 */
@SpringBootTest(properties="app.events.worker.enabled=false")
@ActiveProfiles("local")
class IsolatedReceiptDeliveryTest extends DatabaseTestSupport {
    @Autowired ReliableEvents events;
    @Autowired PlatformTransactionManager manager;
    @Autowired JdbcTemplate jdbc;
    @Autowired ScheduledObjectOperations scheduled;
    @Autowired List<TransactionalBusinessEvents.Consumer> consumers;
    @Autowired Endpoint endpoint;

    /** 验证真实提交后派发、独立消费回执、租户隔离和事务回滚。 */
    @Test void onlyCommittedTenantEventReachesEndpoint(){
        var route=events.subscriptionCatalog(java.util.Map.of()).stream()
                .filter(r->r.consumer().equals("isolated-receipt-v1")).findFirst().orElseThrow();
        assertThat(route.connector()).containsOnlyKeys("protocol","timeoutMillis","attempts","reconciliationRequired")
                .containsEntry("attempts",1).containsEntry("reconciliationRequired",false);
        var tx=new TransactionTemplate(manager);
        var type=TransactionalBusinessEvents.Type.INBOUND_RECEIPT_POSTED;
        tx.executeWithoutResult(status->{
            events.publish(endpoint.tenant,type,UUID.randomUUID());
            status.setRollbackOnly();
        });
        var id=tx.execute(status->events.publish(endpoint.tenant,type,endpoint.subject));
        var foreign=tx.execute(status->events.publish(UUID.randomUUID(),type,endpoint.subject));
        var worker=new AuthorityEventWorker(events,scheduled,true,consumers);
        worker.process();
        worker.process();
        assertThat(endpoint.received).containsExactly(id.toString());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_event_consumption WHERE tenant_id=UUID_TO_BIN(?) AND event_id=UUID_TO_BIN(?) AND consumer=?",
                Integer.class,endpoint.tenant.toString(),id.toString(),"isolated-receipt-v1")).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_event_consumption WHERE event_id=UUID_TO_BIN(?) AND consumer=?",
                Integer.class,foreign.toString(),"isolated-receipt-v1")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM platform_event_delivery WHERE consumer_id=?",
                Integer.class,"isolated-receipt-v1")).isOne();
    }

    /** 只在此测试上下文登记，避免把未启用连接的实际租户加入订阅。 */
    @TestConfiguration(proxyBeanMethods=false)
    static class Wiring {
        @Bean(destroyMethod="close") Endpoint isolatedEndpoint() throws Exception{return new Endpoint();}
        @Bean SignedReceiptConsumer isolatedReceipt(Endpoint endpoint){
            return new SignedReceiptConsumer(endpoint.tenant,endpoint.server.getAddress().getPort(),2000,event->{
                if(!endpoint.subject.equals(event.subjectId()))throw new SecurityException();
                return endpoint.key;
            },Clock.systemUTC());
        }
    }

    /** 按独立协议端点校验动作、租户、凭据、时间窗与随机数，幂等键只保留在测试内存中。 */
    static final class Endpoint implements AutoCloseable {
        final UUID tenant=UUID.randomUUID(),subject=UUID.randomUUID();
        final Set<String> received=ConcurrentHashMap.newKeySet(),nonces=ConcurrentHashMap.newKeySet();
        final SecretKey key;
        final HttpServer server;
        Endpoint() throws Exception{
            key=KeyGenerator.getInstance("HmacSHA256").generateKey();
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/receipt/v1/",exchange->{
                try(exchange){
                    var body=new String(exchange.getRequestBody().readNBytes(512),StandardCharsets.US_ASCII);
                    var parts=body.split("[|]");
                    var signature=exchange.getRequestHeaders().getFirst("X-Signature");
                    if(parts.length!=7||!"v1".equals(parts[0])||!Set.of("submit","status").contains(parts[1])
                            ||!exchange.getRequestURI().getPath().equals("/receipt/v1/"+parts[1])
                            ||!tenant.toString().equals(parts[2])||!subject.toString().equals(parts[4])
                            ||signature==null||!MessageDigest.isEqual(mac(body),HexFormat.of().parseHex(signature))
                            ||Math.abs(System.currentTimeMillis()-Long.parseLong(parts[5]))>10000||!nonces.add(parts[6])){
                        exchange.sendResponseHeaders(403,-1);return;
                    }
                    if("submit".equals(parts[1]))received.add(parts[3]);
                    String state=received.contains(parts[3])?"DONE":"ABSENT";
                    exchange.getResponseHeaders().add("X-Receipt",HexFormat.of().formatHex(mac("ack|"+body+"|"+state)));
                    exchange.sendResponseHeaders(200,state.length());
                    exchange.getResponseBody().write(state.getBytes(StandardCharsets.US_ASCII));
                }
            });
            server.start();
        }
        private byte[] mac(String value){
            try{
                var mac=Mac.getInstance("HmacSHA256");
                mac.init(key);
                return mac.doFinal(value.getBytes(StandardCharsets.US_ASCII));
            }catch(java.security.GeneralSecurityException error){throw new IllegalStateException(error);}
        }
        /** 释放本次隔离端口。 */
        @Override public void close(){server.stop(0);}
    }
}