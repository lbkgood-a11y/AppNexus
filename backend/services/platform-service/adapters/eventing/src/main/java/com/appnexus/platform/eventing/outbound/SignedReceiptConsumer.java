package com.appnexus.platform.eventing.outbound;

import com.appnexus.contracts.data.TransactionalBusinessEvents.Consumer;
import com.appnexus.contracts.data.TransactionalBusinessEvents.Delivery;
import com.appnexus.contracts.data.TransactionalBusinessEvents.Type;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

/**
 * 隔离连接器只接受可信的入库过账事件。固定本机回环、禁止代理及重定向，不接受请求提供的地址。
 * 每次先查询签名回执，未知状态禁止盲目重发；对端必须按租户和事件号原子去重。
 * 不默认订阅任何租户，只有组合根显式注入独立授权和密钥解析器时才可调用。
 */
public final class SignedReceiptConsumer implements Consumer {
    /** 每次调用重新通过统一授权执行器校验连接及事件归属，拒绝时抛出安全异常。 */
    @FunctionalInterface public interface Authorization {
        /** @return 本次可信投递的专用签名密钥，禁止使用用户凭据 */
        SecretKey require(Delivery delivery);
    }
    private final UUID tenant;
    private final int port;
    private final int timeout;
    private final Authorization authorization;
    private final Clock clock;
    /** {@inheritDoc} */
    @Override public boolean acceptsTenant(UUID candidate){return tenant.equals(candidate);}
    private long nextAttempt;
    private volatile Delivery unresolved;
    private final java.nio.file.Path sharedState;

    /**
     * @param tenant 受信连接实例唯一租户，禁止平台零标识
     * @param port 隔离端点端口，1024 至 65535，禁止默认生产装配
     * @param timeout 单次连接和读取超时，毫秒，100 至 5000
     * @param authorization 每次访问前重验的授权与专用密钥解析端口
     * @param clock 签名时间来源，使用 UTC 时间戳
     */
    public SignedReceiptConsumer(UUID tenant,int port,int timeout,Authorization authorization,Clock clock){
        this(tenant,port,timeout,authorization,clock,null);
    }

    /**
     * 双进程本地连接。共用受保护的本机目录，租户隔离状态文件不包含密钥或单据内容。
     * @param tenant 固定授权租户
     * @param port 仅本机回环服务端口
     * @param timeout 单次连接和读取上限，毫秒
     * @param authorization 每次网络请求前重验
     * @param clock UTC 时钟
     * @param directory 两进程共用的预建私有目录，测试可传空以使用内存状态
     */
    public SignedReceiptConsumer(UUID tenant,int port,int timeout,Authorization authorization,Clock clock,
            java.nio.file.Path directory){
        if(tenant==null||tenant.equals(new UUID(0,0))||port<1024||port>65535||timeout<100||timeout>5000)
            throw new IllegalArgumentException("INVALID_ISOLATED_CONNECTION");
        this.tenant=tenant;
        this.port=port;
        this.timeout=timeout;
        this.authorization=Objects.requireNonNull(authorization);
        this.clock=Objects.requireNonNull(clock);
        if(directory!=null&&(!directory.isAbsolute()||!java.nio.file.Files.isDirectory(directory,java.nio.file.LinkOption.NOFOLLOW_LINKS)))
            throw new IllegalArgumentException("INVALID_CONNECTION_DIRECTORY");
        sharedState=directory==null?null:directory.resolve(tenant+".receipt-v1");
    }

    /** 文件锁只保护本机共享实例。写前强制落盘，崩溃后必须先查签名回执。 */
    private boolean locked(Delivery event,boolean checkOnly){
        try(var channel=java.nio.channels.FileChannel.open(sharedState.resolveSibling(sharedState.getFileName()+".lock"),
                java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.WRITE,java.nio.file.LinkOption.NOFOLLOW_LINKS);
            var lock=channel.tryLock()){
            if(lock==null)throw new IllegalStateException("CONNECTION_BUSY");
            String[] state=readState();
            String pending=state[1];
            if(!pending.isEmpty()&&!pending.equals(event.id().toString()))throw new IllegalStateException("CONNECTION_UNAVAILABLE");
            if(clock.millis()<Long.parseLong(state[0]))throw new IllegalStateException("CONNECTION_RATE_LIMIT");
            saveState(pending);
            if(exchange(event,"status")){
                saveState("");
                return true;
            }
            if(checkOnly)return false;
            // 对端按租户、事件和单据核对幂等，只有签名确认 ABSENT 才允许发送。
            saveState(event.id().toString());
            if(!exchange(event,"submit"))throw new IOException("RECEIPT_UNCONFIRMED");
            saveState("");
            return true;
        }catch(IOException|java.nio.channels.OverlappingFileLockException failure){
            throw new IllegalStateException("RECEIPT_RECONCILIATION_REQUIRED",failure);
        }
    }

    private String[] readState() throws IOException{
        if(java.nio.file.Files.notExists(sharedState))return new String[]{"0",""};
        if(java.nio.file.Files.isSymbolicLink(sharedState)||java.nio.file.Files.size(sharedState)>80)
            throw new IOException("INVALID_RECEIPT_STATE");
        var parts=java.nio.file.Files.readString(sharedState).split(":",-1);
        if(parts.length!=2||!parts[0].matches("[0-9]{1,18}")||
                (!parts[1].isEmpty()&&!UUID.fromString(parts[1]).toString().equals(parts[1])))
            throw new IOException("INVALID_RECEIPT_STATE");
        return parts;
    }

    private void saveState(String pending) throws IOException{
        var temp=java.nio.file.Files.createTempFile(sharedState.getParent(),"receipt-",".tmp");
        try{
            try(var output=java.nio.channels.FileChannel.open(temp,java.nio.file.StandardOpenOption.WRITE)){
                var buffer=StandardCharsets.US_ASCII.encode((clock.millis()+200)+":"+pending);
                while(buffer.hasRemaining())output.write(buffer);
                output.force(true);
            }
            java.nio.file.Files.move(temp,sharedState,java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }finally{java.nio.file.Files.deleteIfExists(temp);}
    }

    private boolean requiresReconciliation(){
        if(sharedState==null)return unresolved!=null;
        try{return !readState()[1].isEmpty();}
        catch(IOException|IllegalArgumentException invalid){return true;}
    }

    /** {@inheritDoc} */
    @Override public Set<Type> types(){return Set.of(Type.INBOUND_RECEIPT_POSTED);}
    /** {@inheritDoc} */
    @Override public String consumerId(){return "isolated-receipt-v1";}

    /** {@inheritDoc} */
    @Override public com.appnexus.contracts.data.TransactionalBusinessEvents.Connector connector(){
        return new com.appnexus.contracts.data.TransactionalBusinessEvents.Connector(
                "ISOLATED_RECEIPT_HMAC_SHA256_V1",timeout,1,requiresReconciliation());
    }

    /** 同一连接串行执行，限制每秒最多五次投递；异常后只允许查回执，不能继续发送。 */
    @Override public synchronized void consume(Delivery event){
        verify(event);
        if(sharedState!=null){locked(event,false);return;}
        if(unresolved!=null||clock.millis()<nextAttempt)throw new IllegalStateException("CONNECTION_UNAVAILABLE");
        nextAttempt=clock.millis()+200;
        try{
            if(exchange(event,"status"))return;
            if(!exchange(event,"submit"))throw new IOException();
        }catch(SecurityException refusal){
            // 保持平台永久拒绝分类，撤权后不能作为瞬时网络错误自动重试。
            throw refusal;
        }catch(IOException failure){
            unresolved=event;
            throw new IllegalStateException("RECEIPT_RECONCILIATION_REQUIRED",failure);
        }
    }

    /** 只查询原事件，签名确认成功后恢复连接；未知或拒绝均不生成写请求。 */
    public synchronized boolean reconcile(Delivery event){
        verify(event);
        if(sharedState!=null)return locked(event,true);
        try{
            boolean confirmed=exchange(event,"status");
            if(confirmed&&event.equals(unresolved))unresolved=null;
            return confirmed;
        }catch(IOException failure){
            throw new IllegalStateException("RECEIPT_UNAVAILABLE",failure);
        }
    }

    private void verify(Delivery event){
        if(event==null||!tenant.equals(event.tenant())||!types().contains(event.type())
                ||event.id()==null||event.subjectId()==null)throw new SecurityException("INVALID_EVENT");
    }

    /** 请求和回执分别签名，绑定版本、动作、租户、幂等键、单据、时间与一次性随机数。 */
    private boolean exchange(Delivery event,String action) throws IOException {
        var key=authorization.require(event);
        var body="v1|"+action+"|"+tenant+"|"+event.id()+"|"+event.subjectId()+"|"+clock.millis()+"|"+UUID.randomUUID();
        var connection=(HttpURLConnection)URI.create("http://127.0.0.1:"+port+"/receipt/v1/"+action)
                .toURL().openConnection(Proxy.NO_PROXY);
        try{
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(timeout);
            connection.setReadTimeout(timeout);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(body.length());
            connection.setRequestProperty("Content-Type","text/plain; charset=US-ASCII");
            connection.setRequestProperty("X-Signature",sign(key,body));
            try(var stream=connection.getOutputStream()){stream.write(body.getBytes(StandardCharsets.US_ASCII));}
            if(connection.getResponseCode()!=200)throw new IOException("INVALID_RECEIPT_STATUS");
            String state;
            try(var stream=connection.getInputStream()){
                state=new String(stream.readNBytes(10),StandardCharsets.US_ASCII);
            }
            String signature=connection.getHeaderField("X-Receipt");
            if(!Set.of("DONE","ABSENT").contains(state)||signature==null||
                    !MessageDigest.isEqual(sign(key,"ack|"+body+"|"+state).getBytes(StandardCharsets.US_ASCII),
                            signature.getBytes(StandardCharsets.US_ASCII)))throw new SecurityException("INVALID_RECEIPT");
            return "DONE".equals(state);
        }finally{connection.disconnect();}
    }

    /** 仅对固定 ASCII 协议签名，不输出原始密钥。 */
    static String sign(SecretKey key,String body){
        try{
            var mac=Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.US_ASCII)));
        }catch(GeneralSecurityException failure){throw new SecurityException("SIGNING_UNAVAILABLE",failure);}
    }
}