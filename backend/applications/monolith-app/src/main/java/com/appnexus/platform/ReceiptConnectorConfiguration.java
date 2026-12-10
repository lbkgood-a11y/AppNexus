package com.appnexus.platform;

import com.appnexus.contracts.businessobject.BusinessObjects.ScheduledOperations;
import com.appnexus.platform.eventing.outbound.SignedReceiptConsumer;
import com.appnexus.platform.tenant.TaskManagement;
import com.appnexus.platform.tenant.TenantDirectory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** 仅在本地显式配置的租户启用独立回环回执。不会为现有租户选择默认连接。 */
@Configuration(proxyBeanMethods=false)
@Profile("local")
@ConditionalOnProperty(name="app.receipt.connector.enabled",havingValue="true")
public class ReceiptConnectorConfiguration {
    /**
     * @param tenant 专属租户，由部署环境指定，禁止请求传入
     * @param port 回环接收端端口，1024 至 65535
     * @param timeout 连接与读取超时，100 至 5000 毫秒
     * @param credential 本机受保护的专用二进制密钥文件绝对路径，每次签名重新读取
     * @param state 预建的双进程共享状态目录
     * @param operations 平台固定机器操作校验器
     * @param tenants 可信租户启用状态
     * @return 仅处理本租户已过账事件的受控消费者
     */
    @Bean
    SignedReceiptConsumer receiptConnector(@Value("${app.receipt.connector.tenant}") UUID tenant,
            @Value("${app.receipt.connector.port}") int port,@Value("${app.receipt.connector.timeout}") int timeout,
            @Value("${app.receipt.connector.credential}") Path credential,@Value("${app.receipt.connector.state}") Path state,
            ObjectProvider<ScheduledOperations> operations,ObjectProvider<TenantDirectory> tenants){
        if(!credential.isAbsolute()||!state.isAbsolute())throw new IllegalArgumentException("RECEIPT_PATH_REQUIRED");
        return new SignedReceiptConsumer(tenant,port,timeout,event->{
            operations.getObject().require(TaskManagement.DELIVER_RECEIPT,TaskManagement.RECEIPT_AUTHORITY);
            if(!tenant.equals(event.tenant())||!tenants.getObject().enabled(tenant))
                throw new SecurityException("RECEIPT_TENANT_DENIED");
            // 密钥撤销或替换在下一次查询或发送前生效，禁止回退到应用签名密钥。
            try(var stream=Files.newInputStream(credential,LinkOption.NOFOLLOW_LINKS)){
                var bytes=stream.readNBytes(33);
                try{
                    if(bytes.length!=32)throw new SecurityException("RECEIPT_CREDENTIAL_INVALID");
                    return new SecretKeySpec(bytes,"HmacSHA256");
                }finally{Arrays.fill(bytes,(byte)0);}
            }catch(IOException unavailable){throw new SecurityException("RECEIPT_CREDENTIAL_UNAVAILABLE");}
        },Clock.systemUTC(),state);
    }
}
