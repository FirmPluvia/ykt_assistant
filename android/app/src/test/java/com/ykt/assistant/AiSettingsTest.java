package com.ykt.assistant;
import android.content.Context;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class AiSettingsTest {
    Context context;AiSettings settings;
    @Before public void setup()throws Exception{context=RuntimeEnvironment.getApplication();context.getSharedPreferences("ai_settings",0).edit().clear().commit();javax.crypto.KeyGenerator g=javax.crypto.KeyGenerator.getInstance("AES");g.init(128);javax.crypto.SecretKey key=g.generateKey();settings=new AiSettings(context,new AiSettings.CipherCodec(create->key));}
    void save(String key,boolean clear)throws Exception{settings.save("https://ai.example/v1","model",key,clear,true,false,false,()->false);}
    @Test public void keyIsEncryptedAndBlankSaveRetainsIt()throws Exception{save("very-private-key",false);String disk=context.getSharedPreferences("ai_settings",0).getAll().toString();assertFalse(disk.contains("very-private-key"));assertTrue(settings.preview().hasKey);assertEquals("very-private-key",settings.read().key);long revision=settings.revision();save("",false);assertEquals("very-private-key",settings.read().key);assertTrue(settings.revision()>revision);}
    @Test public void explicitKeyClearAndConfigurationClearHaveSeparateEffects()throws Exception{save("private-key",false);save("",true);assertEquals("",settings.read().key);assertTrue(settings.preview().configured());long revision=settings.revision();settings.clear();assertFalse(settings.preview().configured());assertFalse(settings.preview().hasKey);assertTrue(settings.revision()>revision);}
    @Test public void tamperedCipherDoesNotBecomePlaintextOrSilentlyAnonymous()throws Exception{save("private-key",false);context.getSharedPreferences("ai_settings",0).edit().putString("encrypted_key","broken").commit();try{settings.read();fail();}catch(Exception e){assertTrue(e.getMessage().contains("Key"));assertFalse(e.getMessage().contains("private-key"));}save("",true);assertEquals("",settings.read().key);}
    @Test public void cancellationAndInvalidConfigurationDoNotOverwriteAcceptedSettings()throws Exception{save("private-key",false);long revision=settings.revision();settings.save("https://other.example","new","other-key",false,false,true,true,()->true);assertEquals(revision,settings.revision());assertEquals("private-key",settings.read().key);try{settings.save("http://other.example","new","x",false,false,false,false,()->false);fail();}catch(IllegalArgumentException expected){}assertEquals(revision,settings.revision());}
    @Test public void presetsEncryptKeysUpdateByNameApplyAndDelete()throws Exception{
        AiSettings.Preset ds=settings.savePreset("DeepSeek","https://api.deepseek.com/v1","deepseek-chat","ds-secret",false,true,"",()->false);
        String disk=context.getSharedPreferences("ai_settings",0).getAll().toString();assertFalse(disk.contains("ds-secret"));assertEquals(1,settings.presets().size());assertTrue(ds.hasKey);
        AiSettings.Preset gpt=settings.savePreset("GPT","https://api.openai.com/v1","gpt-4o","oa-secret",true,false,"",()->false);
        assertEquals(2,settings.presets().size());
        long rev=settings.revision();settings.applyPreset(ds.id,()->false);assertTrue(settings.revision()>rev);assertEquals("deepseek-chat",settings.read().model);assertEquals("ds-secret",settings.read().key);assertTrue(settings.read().autoFill);
        AiSettings.Preset updated=settings.savePreset("DeepSeek","https://api.deepseek.com/v1","deepseek-reasoner","",true,false,"",()->false);
        assertEquals(2,settings.presets().size());assertEquals(ds.id,updated.id);
        settings.applyPreset(updated.id,()->false);assertEquals("deepseek-reasoner",settings.read().model);assertEquals("ds-secret",settings.read().key);assertTrue(settings.read().includeImage);
        settings.deletePreset(gpt.id);assertEquals(1,settings.presets().size());
        AiSettings.Preset claude=settings.savePreset("Claude",AiConfig.PROTOCOL_ANTHROPIC,"https://api.anthropic.com/v1","claude-sonnet-4-5","claude-key",true,false,"",()->false);
        assertEquals(AiConfig.PROTOCOL_ANTHROPIC,claude.protocol);
        settings.applyPreset(claude.id,()->false);assertEquals(AiConfig.PROTOCOL_ANTHROPIC,settings.read().protocol);assertEquals("https://api.anthropic.com/v1/messages",settings.read().endpoint.toString());assertEquals("claude-key",settings.read().key);
        settings.clear();assertTrue(settings.presets().isEmpty());
    }
    @Test public void autoSubmitDelayComputesFixedRatioAndSafeDeadlineCap(){
        assertFalse(settings.preview().autoSubmit);
        assertEquals(5000L,AiSettings.computeAutoSubmitDelayMs(AiSettings.AUTO_DELAY_FIXED,5,50,60000L,60000L));
        assertEquals(30000L,AiSettings.computeAutoSubmitDelayMs(AiSettings.AUTO_DELAY_RATIO,5,50,60000L,60000L));
        assertEquals(29700L,AiSettings.computeAutoSubmitDelayMs(AiSettings.AUTO_DELAY_RATIO,5,33,90000L,90000L));
        assertEquals(5000L,AiSettings.computeAutoSubmitDelayMs(AiSettings.AUTO_DELAY_RATIO,5,50,0L,-1L));
        assertEquals(48000L,AiSettings.computeAutoSubmitDelayMs(AiSettings.AUTO_DELAY_FIXED,120,50,60000L,50000L));
        settings.saveAutoSubmit(true,AiSettings.AUTO_DELAY_RATIO,8,33);
        AiSettings.Preview p=settings.preview();
        assertTrue(p.autoSubmit);assertEquals(AiSettings.AUTO_DELAY_RATIO,p.autoSubmitMode);assertEquals(8,p.autoSubmitSeconds);assertEquals(33,p.autoSubmitPercent);
    }
}
