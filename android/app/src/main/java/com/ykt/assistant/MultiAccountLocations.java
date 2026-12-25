package com.ykt.assistant;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Each recipient queries and submits its own location round, using its own session and proof. */
final class MultiAccountLocations implements AutoCloseable {
    interface Factory{RainApi open(AccountStore.Account account)throws Exception;}
    interface Source{LocationCheckin read()throws Exception;}
    interface Progress{void update(AccountStore.Account account,String state);}
    static final class Result{final AccountStore.Account account;final boolean success;final String message;Result(AccountStore.Account a,boolean s,String m){account=a;success=s;message=m;}}
    private final AccountStore store;private final Factory factory;private final Set<String> submitted;private final AtomicBoolean cancelled=new AtomicBoolean(),started=new AtomicBoolean();
    private final Set<RainApi> activeClients=ConcurrentHashMap.newKeySet();
    MultiAccountLocations(AccountStore store,Factory factory,Set<String> submitted){this.store=store;this.factory=factory;this.submitted=submitted;}
    List<Result> run(List<AccountStore.Account> accounts,int service,String active,LocationCheckin expected,LocationCheckin.Point selected,Source source,BooleanSupplier valid,Progress progress){
        return run(accounts,service,active,expected,selected,source,valid,false,progress);
    }
    List<Result> run(List<AccountStore.Account> accounts,int service,String active,LocationCheckin expected,LocationCheckin.Point selected,Source source,BooleanSupplier valid,boolean concurrent,Progress progress){
        if(!started.compareAndSet(false,true))throw new IllegalStateException("操作已开始");
        List<Result> results=new ArrayList<>();Set<String> seen=ConcurrentHashMap.newKeySet();
        if(!concurrent||accounts.size()<=1){
            for(AccountStore.Account account:accounts){
                if(cancelled.get()||!valid.getAsBoolean())break;
                boolean okKey=account.service==service&&!account.key.equals(active)&&seen.add(account.key)&&store.get(account.key)!=null;
                Result r=runOne(account,okKey,expected,selected,source,true,valid,progress);
                if(r!=null)results.add(r);
            }
            return results;
        }
        Exception originError=null;
        try{
            LocationCoordinates.validate(selected);if(expected==null||expected.point==null)throw new Exception("缺少本轮位置签到目标，请重新查询");
            verifyOrigin(expected,source);
        }catch(Exception e){originError=e;}
        final Exception sharedError=originError;
        ExecutorService pool=Executors.newFixedThreadPool(Math.min(accounts.size(),4));
        try{
            List<Future<Result>> futures=new ArrayList<>();
            for(AccountStore.Account account:accounts){
                boolean okKey=account.service==service&&!account.key.equals(active)&&seen.add(account.key)&&store.get(account.key)!=null;
                futures.add(pool.submit(()->{
                    if(cancelled.get()||!valid.getAsBoolean())return null;
                    if(sharedError!=null){String msg=errorMessage(sharedError);progress.update(account,msg);return new Result(account,false,msg);}
                    return runOne(account,okKey,expected,selected,source,false,valid,progress);
                }));
            }
            for(Future<Result> f:futures){try{Result r=f.get();if(r!=null)results.add(r);}catch(Exception ignored){}}
        }finally{pool.shutdownNow();}
        return results;
    }
    private void verifyOrigin(LocationCheckin expected,Source source)throws Exception{
        LocationCheckin origin=source.read();
        if(origin.point==null&&!origin.signed)throw new Exception("当前课堂未返回可确认的位置签到目标");
        if(!expected.lesson.equals(origin.lesson)||origin.round!=expected.round||origin.point!=null&&!expected.point.same(origin.point)||!origin.sessionId.isEmpty()&&!origin.sessionId.equals(expected.sessionId))throw new Exception("当前课堂位置签到轮次已变化，请重新确认");
    }
    private Result runOne(AccountStore.Account account,boolean okKey,LocationCheckin expected,LocationCheckin.Point selected,Source source,boolean checkOrigin,BooleanSupplier valid,Progress progress){
        RainApi api=null;
        try{
            LocationCoordinates.validate(selected);if(expected==null||expected.point==null)throw new Exception("缺少本轮位置签到目标，请重新查询");
            if(!okKey)throw new Exception("账号已移除、服务器不一致或重复选择");
            if(checkOrigin)verifyOrigin(expected,source);
            if(cancelled.get()||!valid.getAsBoolean())return null;
            progress.update(account,"正在校验账号…");api=factory.open(account);activeClients.add(api);
            if(cancelled.get()){api.cancel();return null;}
            JSONObject profile=api.profile();if(!account.uid.equals(profile.optString("user_id")))throw new Exception("账号身份不符，请重新登录");api.promoteSession(store.storage(account.key));
            if(cancelled.get()||!valid.getAsBoolean())return null;
            if(!api.restoreLesson(expected.lesson,cancelled::get))throw new Exception("缺少该账号的课堂凭证，请先签到入课");
            if(cancelled.get()||!valid.getAsBoolean())return null;
            LocationCheckin info=api.locationInfo();String key=account.key+"|"+expected.key();String message;boolean success;
            if(info.signed){success=true;message="位置签到已确认，已跳过";}
            else{info.requireAvailable();if(!expected.point.same(info.point)||!expected.sessionId.isEmpty()&&!expected.sessionId.equals(info.sessionId))throw new Exception("该账号的位置签到目标或轮次不一致");boolean pending;synchronized(submitted){pending=submitted.contains(key);}if(info.submitted||pending){success=false;message="本轮已提交，尚未确认，未重复发送";}
                else{if(cancelled.get()||!valid.getAsBoolean()||store.get(account.key)==null)return null;progress.update(account,"正在位置签到…");LocationCheckin result=api.submitServerLocation(info,selected);if(result.submitted||result.signed)synchronized(submitted){submitted.add(key);}success=result.signed;message=success?"位置签到成功":"位置已提交，尚未确认";}}
            progress.update(account,message);return new Result(account,success,message);
        }catch(Exception e){if(cancelled.get()||!valid.getAsBoolean())return null;String message=errorMessage(e);progress.update(account,message);return new Result(account,false,message);}
        finally{if(api!=null){activeClients.remove(api);api.close();}}
    }
    private static String errorMessage(Exception e){return e instanceof RainApi.Failure?e.getMessage():e.getMessage()!=null&&(e.getMessage().contains("账号")||e.getMessage().contains("签到")||e.getMessage().contains("坐标")||e.getMessage().contains("纬度")||e.getMessage().contains("经度"))?e.getMessage():"账号校验或位置签到失败，请重新查询";}
    boolean cancelled(){return cancelled.get();}
    @Override public void close(){cancelled.set(true);for(RainApi api:activeClients)api.cancel();}
}
