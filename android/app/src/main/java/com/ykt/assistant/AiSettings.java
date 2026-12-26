package com.ykt.assistant;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import org.json.JSONArray;
import org.json.JSONObject;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Only the API Key is encrypted. No key is ever prefilled into a UI or exported. */
final class AiSettings {
    static final int MAX_PRESETS=20;
    static final String AUTO_DELAY_FIXED="fixed",AUTO_DELAY_RATIO="ratio";
    static final int DEFAULT_AUTO_DELAY_SECONDS=0,MAX_AUTO_DELAY_SECONDS=600,DEFAULT_AUTO_DELAY_PERCENT=50,MIN_AUTO_DELAY_PERCENT=1,MAX_AUTO_DELAY_PERCENT=95;
    interface SecretCodec {String encrypt(String plain)throws Exception;String decrypt(String encrypted)throws Exception;}
    static final class CipherCodec implements SecretCodec {
        interface KeySource {SecretKey key(boolean create)throws Exception;}
        private final KeySource source;
        CipherCodec(KeySource source){this.source=source;}
        public String encrypt(String plain)throws Exception{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,source.key(true));return Base64.getEncoder().encodeToString(c.getIV())+":"+Base64.getEncoder().encodeToString(c.doFinal(plain.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        public String decrypt(String encrypted)throws Exception{String[] parts=encrypted.split(":",-1);if(parts.length!=2)throw new Exception();Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,source.key(false),new GCMParameterSpec(128,Base64.getDecoder().decode(parts[0])));return new String(c.doFinal(Base64.getDecoder().decode(parts[1])),java.nio.charset.StandardCharsets.UTF_8);}
    }
    static final class Preview {
        final String protocol,endpoint,model,httpApproval,autoSubmitMode,activePresetId,activePresetName;final boolean hasKey,jsonMode,includeImage,autoFill,autoSubmitAfterFill,autoSubmit;final int autoSubmitSeconds,autoSubmitPercent;final long revision;
        Preview(SharedPreferences p){protocol=AiConfig.normalizeProtocol(p.getString("protocol",AiConfig.PROTOCOL_OPENAI));endpoint=p.getString("endpoint","");httpApproval=p.getString("http_origin","");model=p.getString("model","");hasKey=!p.getString("encrypted_key","").isEmpty();jsonMode=true;includeImage=p.getBoolean("include_image",false);autoFill=p.getBoolean("auto_fill",true);autoSubmitAfterFill=autoFill&&p.getBoolean("auto_submit_after_fill",false);autoSubmit=p.getBoolean("auto_submit",false);autoSubmitMode=normalizeAutoSubmitMode(p.getString("auto_submit_mode",AUTO_DELAY_FIXED));autoSubmitSeconds=clampFixedSeconds(p.getInt("auto_submit_seconds",DEFAULT_AUTO_DELAY_SECONDS));autoSubmitPercent=clampPercent(p.getInt("auto_submit_percent",DEFAULT_AUTO_DELAY_PERCENT));activePresetId=p.getString("active_preset_id","");activePresetName=p.getString("active_preset_name","");revision=p.getLong("revision",0);}
        boolean configured(){return !endpoint.isEmpty()&&!model.isEmpty();}
        String accountStatus(){if(!configured())return "未配置";return activePresetName.isEmpty()?"已配置":activePresetName;}
        String summary(){if(!configured())return "未配置接口与模型";try{return model+" · "+AiConfig.protocolShortLabel(protocol)+" · "+new AiConfig(protocol,endpoint,model,"",jsonMode,includeImage,autoFill,httpApproval).origin();}catch(IllegalArgumentException e){return "配置无效，请重新设置";}}
    }
    static final class Preset {
        final String id,name,protocol,endpoint,model,httpApproval;final boolean hasKey,includeImage,autoFill;
        Preset(String id,String name,String protocol,String endpoint,String model,String httpApproval,boolean hasKey,boolean includeImage,boolean autoFill){
            this.id=id;this.name=name;this.protocol=AiConfig.normalizeProtocol(protocol);this.endpoint=endpoint;this.model=model;this.httpApproval=httpApproval;this.hasKey=hasKey;this.includeImage=includeImage;this.autoFill=autoFill;
        }
        String summary(){try{return AiConfig.protocolShortLabel(protocol)+" · "+model+" · "+new AiConfig(protocol,endpoint,model,"",true,includeImage,autoFill,httpApproval).origin();}catch(IllegalArgumentException e){return AiConfig.protocolShortLabel(protocol)+" · "+model;}}
    }
    private static final Object LOCK=new Object();
    private static final String ALIAS="rain.assistant.ai.key.v1";
    private final SharedPreferences prefs;private final SecretCodec secrets;
    AiSettings(Context context){this(context,new CipherCodec(create->{KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);SecretKey key=(SecretKey)store.getKey(ALIAS,null);if(key!=null)return key;if(!create)throw new Exception();KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());return generator.generateKey();}));}
    AiSettings(Context context,SecretCodec secrets){prefs=context.getSharedPreferences("ai_settings",Context.MODE_PRIVATE);this.secrets=secrets;}
    Preview preview(){synchronized(LOCK){return new Preview(prefs);}}
    long revision(){return preview().revision;}
    String readKey()throws Exception{synchronized(LOCK){String encrypted=prefs.getString("encrypted_key","");if(encrypted.isEmpty())return "";try{return secrets.decrypt(encrypted);}catch(Exception e){throw new Exception("本机 AI Key 无法读取，请在 AI 设置中输入新 Key 或清除已保存的 Key");}}}
    AiConfig read()throws Exception{synchronized(LOCK){Preview p=new Preview(prefs);String key=readKey();return new AiConfig(p.protocol,p.endpoint,p.model,key,p.jsonMode,p.includeImage,p.autoFill,p.httpApproval);}}
    void save(String endpoint,String model,String newKey,boolean clearKey,boolean jsonMode,boolean includeImage,boolean autoFill,BooleanSupplier cancelled)throws Exception{
        save(AiConfig.PROTOCOL_OPENAI,endpoint,model,newKey,clearKey,jsonMode,includeImage,autoFill,"",cancelled);
    }
    void save(String endpoint,String model,String newKey,boolean clearKey,boolean jsonMode,boolean includeImage,boolean autoFill,String httpApproval,BooleanSupplier cancelled)throws Exception{
        save(AiConfig.PROTOCOL_OPENAI,endpoint,model,newKey,clearKey,jsonMode,includeImage,autoFill,httpApproval,cancelled);
    }
    void save(String protocol,String endpoint,String model,String newKey,boolean clearKey,boolean jsonMode,boolean includeImage,boolean autoFill,String httpApproval,BooleanSupplier cancelled)throws Exception{
        synchronized(LOCK){
            if(cancelled.getAsBoolean())return;
            if(clearKey&&newKey!=null&&!newKey.trim().isEmpty())throw new IllegalArgumentException("输入新 Key 和清除旧 Key 请只选择一种操作");
            AiConfig checked=new AiConfig(protocol,endpoint,model,newKey,jsonMode,includeImage,autoFill,httpApproval);String encrypted=prefs.getString("encrypted_key","");
            try{if(!checked.key.isEmpty())encrypted=secrets.encrypt(checked.key);else if(clearKey)encrypted="";else if(!encrypted.isEmpty())secrets.decrypt(encrypted);}catch(Exception e){throw new Exception("AI Key 加密保存或读取失败，请重新输入 Key，或清除旧 Key 后重试");}
            if(cancelled.getAsBoolean())return;
            if(!prefs.edit().putString("protocol",checked.protocol).putString("endpoint",checked.endpoint.toString()).putString("model",checked.model).putString("http_origin",checked.endpoint.isHttps()?"":httpApproval).putString("encrypted_key",encrypted).putBoolean("json_mode",true).putBoolean("include_image",includeImage).putBoolean("auto_fill",autoFill).putLong("revision",prefs.getLong("revision",0)+1).commit())throw new Exception("无法保存 AI 配置，请重试");
        }
    }
    Preset saveActivePreset(String presetId,String presetName,String protocol,String endpoint,String model,String newKey,boolean clearKey,boolean jsonMode,boolean includeImage,boolean autoFill,String httpApproval,BooleanSupplier cancelled)throws Exception{
        synchronized(LOCK){
            if(cancelled.getAsBoolean())return null;
            String cleanName=presetName==null?"":presetName.trim();
            if(cleanName.isEmpty()||cleanName.length()>64||cleanName.chars().anyMatch(c->c<32||c==127))throw new IllegalArgumentException("请输入有效的预设名称，最多 64 个字符");
            if(clearKey&&newKey!=null&&!newKey.trim().isEmpty())throw new IllegalArgumentException("输入新 Key 和清除旧 Key 请只选择一种操作");
            AiConfig checked=new AiConfig(protocol,endpoint,model,newKey,jsonMode,includeImage,autoFill,httpApproval);
            JSONArray array=rawPresets();
            int existing=-1;
            if(presetId!=null&&!presetId.trim().isEmpty()){
                for(int i=0;i<array.length();i++){JSONObject o=array.optJSONObject(i);if(o!=null&&presetId.equals(o.optString("id",""))){existing=i;break;}}
            }
            if(existing<0){
                for(int i=0;i<array.length();i++){JSONObject o=array.optJSONObject(i);if(o!=null&&cleanName.equals(o.optString("name",""))){existing=i;break;}}
            }
            if(existing<0&&array.length()>=MAX_PRESETS)throw new IllegalArgumentException("最多保存 "+MAX_PRESETS+" 个预设，请先删除不需要的预设");
            String encrypted=prefs.getString("encrypted_key","");
            try{
                if(!checked.key.isEmpty())encrypted=secrets.encrypt(checked.key);
                else if(clearKey)encrypted="";
                else if(!encrypted.isEmpty())secrets.decrypt(encrypted);
                else if(existing>=0&&!array.getJSONObject(existing).optString("encrypted_key","").isEmpty()){encrypted=array.getJSONObject(existing).optString("encrypted_key","");secrets.decrypt(encrypted);}
            }catch(Exception e){throw new Exception("AI Key 加密保存或读取失败，请重新输入 Key，或清除旧 Key 后重试");}
            if(cancelled.getAsBoolean())return null;
            String id=existing>=0?array.getJSONObject(existing).optString("id",UUID.randomUUID().toString()):UUID.randomUUID().toString();
            String savedHttp=checked.endpoint.isHttps()?"":httpApproval;
            JSONObject entry=new JSONObject().put("id",id).put("name",cleanName).put("protocol",checked.protocol).put("endpoint",checked.endpoint.toString()).put("model",checked.model).put("http_origin",savedHttp).put("encrypted_key",encrypted).put("include_image",includeImage).put("auto_fill",autoFill);
            if(existing>=0)array.put(existing,entry);else array.put(entry);
            if(!prefs.edit()
                .putString("protocol",checked.protocol)
                .putString("endpoint",checked.endpoint.toString())
                .putString("model",checked.model)
                .putString("http_origin",savedHttp)
                .putString("encrypted_key",encrypted)
                .putBoolean("json_mode",true)
                .putBoolean("include_image",includeImage)
                .putBoolean("auto_fill",autoFill)
                .putString("active_preset_id",id)
                .putString("active_preset_name",cleanName)
                .putString("presets",array.toString())
                .putLong("revision",prefs.getLong("revision",0)+1)
                .commit())throw new Exception("无法保存 AI 配置，请重试");
            return new Preset(id,cleanName,checked.protocol,checked.endpoint.toString(),checked.model,savedHttp,!encrypted.isEmpty(),includeImage,autoFill);
        }
    }
    List<Preset> presets(){
        synchronized(LOCK){
            List<Preset> list=new ArrayList<>();JSONArray array=rawPresets();
            for(int i=0;i<array.length();i++){
                JSONObject o=array.optJSONObject(i);if(o==null)continue;
                String id=o.optString("id",""),name=o.optString("name",""),ep=o.optString("endpoint",""),m=o.optString("model","");
                if(id.isEmpty()||name.isEmpty()||ep.isEmpty()||m.isEmpty())continue;
                list.add(new Preset(id,name,o.optString("protocol",AiConfig.PROTOCOL_OPENAI),ep,m,o.optString("http_origin",""),!o.optString("encrypted_key","").isEmpty(),o.optBoolean("include_image",false),o.optBoolean("auto_fill",false)));
            }
            return list;
        }
    }
    Preset savePreset(String name,String endpoint,String model,String newKey,boolean includeImage,boolean autoFill,String httpApproval,BooleanSupplier cancelled)throws Exception{
        return savePreset(name,AiConfig.PROTOCOL_OPENAI,endpoint,model,newKey,includeImage,autoFill,httpApproval,cancelled);
    }
    Preset savePreset(String name,String protocol,String endpoint,String model,String newKey,boolean includeImage,boolean autoFill,String httpApproval,BooleanSupplier cancelled)throws Exception{
        synchronized(LOCK){
            if(cancelled.getAsBoolean())return null;
            String cleanName=name==null?"":name.trim();
            if(cleanName.isEmpty()||cleanName.length()>64||cleanName.chars().anyMatch(c->c<32||c==127))throw new IllegalArgumentException("请输入有效的预设名称，最多 64 个字符");
            AiConfig checked=new AiConfig(protocol,endpoint,model,newKey,true,includeImage,autoFill,httpApproval);
            JSONArray array=rawPresets();int existing=-1;
            for(int i=0;i<array.length();i++){JSONObject o=array.optJSONObject(i);if(o!=null&&cleanName.equals(o.optString("name",""))){existing=i;break;}}
            if(existing<0&&array.length()>=MAX_PRESETS)throw new IllegalArgumentException("最多保存 "+MAX_PRESETS+" 个预设，请先删除不需要的预设");
            String encrypted="";
            try{
                if(!checked.key.isEmpty())encrypted=secrets.encrypt(checked.key);
                else if(existing>=0&&!array.getJSONObject(existing).optString("encrypted_key","").isEmpty()){encrypted=array.getJSONObject(existing).optString("encrypted_key","");secrets.decrypt(encrypted);}
                else if(!prefs.getString("encrypted_key","").isEmpty()){encrypted=prefs.getString("encrypted_key","");secrets.decrypt(encrypted);}
            }catch(Exception e){throw new Exception("AI Key 加密保存或读取失败，请重新输入 Key 后重试");}
            if(cancelled.getAsBoolean())return null;
            String id=existing>=0?array.getJSONObject(existing).optString("id",UUID.randomUUID().toString()):UUID.randomUUID().toString();
            JSONObject entry=new JSONObject().put("id",id).put("name",cleanName).put("protocol",checked.protocol).put("endpoint",checked.endpoint.toString()).put("model",checked.model).put("http_origin",checked.endpoint.isHttps()?"":httpApproval).put("encrypted_key",encrypted).put("include_image",includeImage).put("auto_fill",autoFill);
            if(existing>=0)array.put(existing,entry);else array.put(entry);
            if(!prefs.edit().putString("presets",array.toString()).commit())throw new Exception("无法保存预设，请重试");
            return new Preset(id,cleanName,checked.protocol,checked.endpoint.toString(),checked.model,checked.endpoint.isHttps()?"":httpApproval,!encrypted.isEmpty(),includeImage,autoFill);
        }
    }
    Preset applyPreset(String id,BooleanSupplier cancelled)throws Exception{
        synchronized(LOCK){
            if(cancelled.getAsBoolean())return null;
            JSONArray array=rawPresets();JSONObject target=null;
            for(int i=0;i<array.length();i++){JSONObject o=array.optJSONObject(i);if(o!=null&&o.optString("id","").equals(id)){target=o;break;}}
            if(target==null)throw new IllegalArgumentException("预设不存在或已删除");
            String protocol=AiConfig.normalizeProtocol(target.optString("protocol",AiConfig.PROTOCOL_OPENAI));
            String ep=target.optString("endpoint",""),m=target.optString("model",""),httpOrigin=target.optString("http_origin",""),encrypted=target.optString("encrypted_key","");
            String presetName=target.optString("name","");
            boolean inc=target.optBoolean("include_image",false),fill=target.optBoolean("auto_fill",false);
            String plainKey="";
            try{if(!encrypted.isEmpty())plainKey=secrets.decrypt(encrypted);}catch(Exception e){throw new Exception("该预设保存的 AI Key 无法读取，请重新输入并保存预设");}
            AiConfig checked=new AiConfig(protocol,ep,m,plainKey,true,inc,fill,httpOrigin);
            if(cancelled.getAsBoolean())return null;
            if(!prefs.edit().putString("protocol",checked.protocol).putString("endpoint",checked.endpoint.toString()).putString("model",checked.model).putString("http_origin",checked.endpoint.isHttps()?"":httpOrigin).putString("encrypted_key",encrypted).putBoolean("json_mode",true).putBoolean("include_image",inc).putBoolean("auto_fill",fill).putString("active_preset_id",id).putString("active_preset_name",presetName).putLong("revision",prefs.getLong("revision",0)+1).commit())throw new Exception("无法应用预设，请重试");
            return new Preset(id,presetName,checked.protocol,checked.endpoint.toString(),checked.model,checked.endpoint.isHttps()?"":httpOrigin,!encrypted.isEmpty(),inc,fill);
        }
    }
    void deletePreset(String id)throws Exception{
        synchronized(LOCK){
            JSONArray array=rawPresets(),next=new JSONArray();
            for(int i=0;i<array.length();i++){JSONObject o=array.optJSONObject(i);if(o!=null&&!o.optString("id","").equals(id))next.put(o);}
            SharedPreferences.Editor ed=prefs.edit().putString("presets",next.toString());
            if(id!=null&&id.equals(prefs.getString("active_preset_id",""))) ed.remove("active_preset_id").remove("active_preset_name");
            if(!ed.commit())throw new Exception("无法删除预设，请重试");
        }
    }
    private JSONArray rawPresets(){try{return new JSONArray(prefs.getString("presets","[]"));}catch(Exception e){return new JSONArray();}}
    static String normalizeAutoSubmitMode(String mode){return AUTO_DELAY_RATIO.equals(mode)?AUTO_DELAY_RATIO:AUTO_DELAY_FIXED;}
    static int clampFixedSeconds(int seconds){return Math.max(0,Math.min(MAX_AUTO_DELAY_SECONDS,seconds));}
    static int clampPercent(int percent){return Math.max(MIN_AUTO_DELAY_PERCENT,Math.min(MAX_AUTO_DELAY_PERCENT,percent));}
    static int parseFixedSeconds(String raw){String s=raw==null?"":raw.trim();if(s.isEmpty())return DEFAULT_AUTO_DELAY_SECONDS;try{int v=Integer.parseInt(s);if(v<0||v>MAX_AUTO_DELAY_SECONDS)throw new IllegalArgumentException("固定延迟请输入 0～"+MAX_AUTO_DELAY_SECONDS+" 秒");return v;}catch(NumberFormatException e){throw new IllegalArgumentException("固定延迟请输入有效整数秒");}}
    static int parsePercent(String raw){String s=raw==null?"":raw.trim();if(s.isEmpty())return DEFAULT_AUTO_DELAY_PERCENT;try{int v=Integer.parseInt(s);if(v<MIN_AUTO_DELAY_PERCENT||v>MAX_AUTO_DELAY_PERCENT)throw new IllegalArgumentException("比例延迟请输入 "+MIN_AUTO_DELAY_PERCENT+"～"+MAX_AUTO_DELAY_PERCENT+"%");return v;}catch(NumberFormatException e){throw new IllegalArgumentException("比例延迟请输入有效整数百分比");}}
    static long computeAutoSubmitDelayMs(String mode,int fixedSeconds,int ratioPercent,long limitMs,long remainingMs){
        long delayMs;
        if(AUTO_DELAY_RATIO.equals(normalizeAutoSubmitMode(mode))&&limitMs>0) delayMs=Math.round(limitMs*(clampPercent(ratioPercent)/100.0));
        else delayMs=clampFixedSeconds(fixedSeconds)*1000L;
        if(remainingMs>=0){long safeCap=remainingMs>2000L?remainingMs-2000L:0L;delayMs=Math.min(delayMs,safeCap);}
        return Math.max(0L,delayMs);
    }
    void saveAutoSubmitAfterFill(boolean enabled){
        synchronized(LOCK){prefs.edit().putBoolean("auto_submit_after_fill",enabled).apply();}
    }
    void saveAutoSubmit(boolean enabled,String mode,int seconds,int percent){
        synchronized(LOCK){prefs.edit().putBoolean("auto_submit",enabled).putString("auto_submit_mode",normalizeAutoSubmitMode(mode)).putInt("auto_submit_seconds",clampFixedSeconds(seconds)).putInt("auto_submit_percent",clampPercent(percent)).apply();}
    }
    void revokeHttp(){synchronized(LOCK){prefs.edit().remove("http_origin").putLong("revision",prefs.getLong("revision",0)+1).apply();}}
    void clear()throws Exception{synchronized(LOCK){long revision=prefs.getLong("revision",0)+1;if(!prefs.edit().clear().putLong("revision",revision).commit())throw new Exception("无法清除 AI 配置，请重试");}}
}
