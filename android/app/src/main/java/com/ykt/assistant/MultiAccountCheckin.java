package com.ykt.assistant;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Each selected account authenticates and checks in with its own session. */
final class MultiAccountCheckin implements AutoCloseable {
    interface Factory { RainApi open(AccountStore.Account account) throws Exception; }
    interface Progress { void update(AccountStore.Account account,String state); }
    static final class Result { final AccountStore.Account account; final String message; final boolean success; Result(AccountStore.Account account,String message,boolean success) { this.account=account; this.message=message; this.success=success; } }
    private final AtomicBoolean cancelled=new AtomicBoolean(),started=new AtomicBoolean();
    private final Set<RainApi> activeClients=ConcurrentHashMap.newKeySet();
    private final AccountStore store; private final Factory factory;
    MultiAccountCheckin(AccountStore store,Factory factory) { this.store=store; this.factory=factory; }
    List<Result> run(List<AccountStore.Account> selected,int service,String lesson,Progress progress) { return run(selected,service,lesson,null,false,progress); }
    List<Result> run(List<AccountStore.Account> selected,int service,String lesson,String dynamicQrUrl,Progress progress) { return run(selected,service,lesson,dynamicQrUrl,false,progress); }
    List<Result> run(List<AccountStore.Account> selected,int service,String lesson,String dynamicQrUrl,boolean concurrent,Progress progress) {
        if(!started.compareAndSet(false,true)) throw new IllegalStateException("操作已开始");
        List<Result> results=new ArrayList<>(); Set<String> seen=ConcurrentHashMap.newKeySet();
        if(!concurrent||selected.size()<=1) {
            for(AccountStore.Account account:selected) {
                if(cancelled.get()) break;
                Result r=runOne(account,service,lesson,dynamicQrUrl,seen,progress);
                if(r!=null) results.add(r);
            }
            return results;
        }
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(selected.size(),4));
        try {
            List<Future<Result>> futures=new ArrayList<>();
            for(AccountStore.Account account:selected) {
                boolean validKey=account.service==service&&seen.add(account.key);
                futures.add(pool.submit(() -> {
                    if(cancelled.get()) return null;
                    if(!validKey) return new Result(account,"账号服务器不一致或重复选择",false);
                    return runVerified(account,lesson,dynamicQrUrl,progress);
                }));
            }
            for(Future<Result> f:futures) {
                try { Result r=f.get(); if(r!=null) results.add(r); } catch(Exception ignored) {}
            }
        } finally { pool.shutdownNow(); }
        return results;
    }
    private Result runOne(AccountStore.Account account,int service,String lesson,String dynamicQrUrl,Set<String> seen,Progress progress) {
        if(account.service!=service||!seen.add(account.key)) return new Result(account,"账号服务器不一致或重复选择",false);
        return runVerified(account,lesson,dynamicQrUrl,progress);
    }
    private Result runVerified(AccountStore.Account account,String lesson,String dynamicQrUrl,Progress progress) {
        RainApi client=null; progress.update(account,"正在校验账号…");
        try {
            client=factory.open(account); activeClients.add(client);
            if(cancelled.get()) { client.cancel(); return null; }
            JSONObject profile=client.profile(); if(!account.uid.equals(profile.optString("user_id"))) throw new Exception("账号身份不符，请重新登录该账号");
            if(cancelled.get()) return null; client.promoteSession(store.storage(account.key));
            String ticket=null;
            if(dynamicQrUrl!=null&&!dynamicQrUrl.isEmpty()) { progress.update(account,"正在验证动态二维码…"); ticket=client.verifyDynamicQr(dynamicQrUrl); }
            boolean restored=ticket==null&&client.restoreLesson(lesson,cancelled::get); if(cancelled.get()) return null;
            if(!restored) { progress.update(account,"正在签到入课…"); client.checkin(lesson,ticket); }
            String message=restored?"已复用本机课堂凭证":"签到入课成功"; progress.update(account,message); return new Result(account,message,true);
        } catch(Exception error) { if(cancelled.get()) return null; String message=error instanceof RainApi.Failure?error.getMessage():"账号校验或入课失败，请重新登录后重试"; progress.update(account,message); return new Result(account,message,false); }
        finally { if(client!=null) { activeClients.remove(client); client.close(); } }
    }
    boolean cancelled() { return cancelled.get(); }
    @Override public void close() { cancelled.set(true); for(RainApi c:activeClients) c.cancel(); }
}
