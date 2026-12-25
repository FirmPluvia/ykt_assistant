package com.ykt.assistant;

import okhttp3.HttpUrl;

/** OpenAI-compatible endpoint, intentionally separate from all Rain authentication. */
final class AiConfig {
    final HttpUrl endpoint;
    final String model,key;
    final boolean jsonMode,includeImage,autoFill;
    AiConfig(String address,String model,String key,boolean jsonMode,boolean includeImage,boolean autoFill) {
        this(address,model,key,jsonMode,includeImage,autoFill,"");
    }
    AiConfig(String address,String model,String key,boolean jsonMode,boolean includeImage,boolean autoFill,String httpApproval) {
        HttpUrl url=parseBase(address,httpApproval);
        String path=url.encodedPath().replaceAll("/+$","");
        if(path.isEmpty()) path="/v1";
        if(!path.endsWith("/chat/completions")) path+="/chat/completions";
        endpoint=url.newBuilder().encodedPath(path).build();
        this.model=model==null?"":model.trim();
        if(this.model.isEmpty()||this.model.length()>256||this.model.chars().anyMatch(c->c<32||c==127)) throw new IllegalArgumentException("请输入有效的模型名称，最多 256 个字符");
        this.key=validateKey(key);
        this.jsonMode=true;this.includeImage=includeImage;this.autoFill=autoFill;
    }
    static HttpUrl parseBase(String address,String httpApproval) {
        HttpUrl url=HttpUrl.parse(address==null?"":address.trim());
        if(url==null||!url.username().isEmpty()||!url.password().isEmpty()||url.query()!=null||url.fragment()!=null)
            throw new IllegalArgumentException("请输入无用户名、查询参数或片段的接口地址");
        if(!ServiceHttpConsent.allows(url,httpApproval))throw new IllegalArgumentException("请输入 HTTPS 地址，或确认开启「允许 HTTP」");
        return url;
    }
    static HttpUrl modelsEndpoint(String address,String httpApproval) {
        HttpUrl url=parseBase(address,httpApproval);
        String path=url.encodedPath().replaceAll("/+$","");
        if(path.isEmpty()) path="/v1/models";
        else if(path.endsWith("/chat/completions")) path=path.substring(0,path.length()-"/chat/completions".length())+"/models";
        else if(!path.endsWith("/models")) path+="/models";
        return url.newBuilder().encodedPath(path).build();
    }
    static String validateKey(String key) {
        String clean=key==null?"":key.trim();
        if(clean.length()>4096||clean.chars().anyMatch(c->c<33||c>126)) throw new IllegalArgumentException("API Key 不能包含空格、换行或非英文字符");
        return clean;
    }
    String origin() {return endpoint.host()+(endpoint.port()==443?"":":"+endpoint.port());}
}
