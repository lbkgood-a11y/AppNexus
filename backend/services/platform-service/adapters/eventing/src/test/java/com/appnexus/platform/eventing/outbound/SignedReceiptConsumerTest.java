package com.appnexus.platform.eventing.outbound;

import com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery;
import com.appnexus.contracts.data.TransactionalBusinessEvents.Type;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.KeyGenerator;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 对端只监听回环随机端口，按租户和事件幂等；测试完成立即关闭。 */
class SignedReceiptConsumerTest {
    @Test void isolatesTenantRejectsReplayAndReconcilesLostReply() throws Exception{
        var tenant=UUID.randomUUID();
        var event=new Delivery(UUID.randomUUID(),tenant,Type.INBOUND_RECEIPT_POSTED,UUID.randomUUID());
        var key=KeyGenerator.getInstance("HmacSHA256").generateKey();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        Set<String> nonces=ConcurrentHashMap.newKeySet(),done=ConcurrentHashMap.newKeySet();
        var writes=new AtomicInteger();
        var revoked=new AtomicBoolean();
        var tamper=new AtomicBoolean();
        server.createContext("/receipt/v1/",exchange->{
            try(exchange){
                var body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.US_ASCII);
                var parts=body.split("[|]");
                if(parts.length!=7||!parts[2].equals(tenant.toString())||
                        !SignedReceiptConsumer.sign(key,body).equals(exchange.getRequestHeaders().getFirst("X-Signature"))
                        ||Math.abs(System.currentTimeMillis()-Long.parseLong(parts[5]))>5000||!nonces.add(parts[6])){
                    exchange.sendResponseHeaders(403,-1);return;
                }
                String id=parts[2]+":"+parts[3];
                if("submit".equals(parts[1])&&done.add(id)){
                    writes.incrementAndGet();
                    // 对端已经落账，但首次返回晚于读取超时。
                    try{Thread.sleep(650);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
                }
                String state=done.contains(id)?"DONE":"ABSENT";
                exchange.getResponseHeaders().add("X-Receipt",SignedReceiptConsumer.sign(key,
                        "ack|"+body+"|"+(tamper.get()?"INVALID":state)));
                exchange.sendResponseHeaders(200,state.length());
                exchange.getResponseBody().write(state.getBytes(StandardCharsets.US_ASCII));
            }
        });
        server.start();
        try{
            var consumer=new SignedReceiptConsumer(tenant,server.getAddress().getPort(),500,d->{
                if(revoked.get())throw new SecurityException();
                return key;
            },Clock.systemUTC());
            assertThrows(SecurityException.class,()->consumer.consume(new Delivery(event.id(),UUID.randomUUID(),event.type(),event.subjectId())));
            assertThrows(IllegalStateException.class,()->consumer.consume(event));
            assertEquals(1,writes.get());
            assertThrows(IllegalStateException.class,()->consumer.consume(event));
            revoked.set(true);
            assertThrows(SecurityException.class,()->consumer.reconcile(event));
            revoked.set(false);
            tamper.set(true);
            assertThrows(SecurityException.class,()->consumer.reconcile(event));
            tamper.set(false);
            assertTrue(consumer.reconcile(event));
            consumer.consume(event);
            assertThrows(IllegalStateException.class,()->consumer.consume(event));
            assertEquals(1,writes.get());
        }finally{server.stop(0);}
    }
}