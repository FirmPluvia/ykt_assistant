package com.ykt.assistant;

import okhttp3.HttpUrl;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Multi-protocol AI endpoint config, intentionally separate from all Rain authentication. */
final class AiConfig {
    static final String PROTOCOL_OPENAI="openai";
    static final String PROTOCOL_OPENAI_RESPONSES="openai_responses";
    static final String PROTOCOL_ANTHROPIC="anthropic";
    static final String PROTOCOL_GEMINI="gemini";
    static final String PROTOCOL_OLLAMA="ollama";
    static final String[] PROTOCOLS={PROTOCOL_OPENAI,PROTOCOL_OPENAI_RESPONSES,PROTOCOL_ANTHROPIC,PROTOCOL_GEMINI,PROTOCOL_OLLAMA};

    final String protocol;
    final HttpUrl endpoint;
    final String model,key;
    final boolean jsonMode,includeImage,autoFill;

    AiConfig(String address,String model,String key,boolean jsonMode,boolean includeImage,boolean autoFill) {
        this(PROTOCOL_OPENAI,address,model,key,jsonMode,includeImage,autoFill,"");
    }
    AiConfig(String address,String model,String key,boolean jsonMode,boolean includeImage,boolean autoFill,String httpApproval) {
        this(PROTOCOL_OPENAI,address,model,key,jsonMode,includeImage,autoFill,httpApproval);
    }
    AiConfig(String protocol,String address,String model,String key,boolean jsonMode,boolean includeImage,boolean autoFill,String httpApproval) {
        this.protocol=normalizeProtocol(protocol);
        HttpUrl url=parseBase(address,httpApproval);
        this.model=model==null?"":model.trim();
        if(this.model.isEmpty()||this.model.length()>256||this.model.chars().anyMatch(c->c<32||c==127)) throw new IllegalArgumentException("请输入有效的模型名称，最多 256 个字符");
        this.endpoint=resolveEndpoint(this.protocol,url,this.model);
        this.key=validateKey(key);
        this.jsonMode=true;this.includeImage=includeImage;this.autoFill=autoFill;
    }

    static String normalizeProtocol(String value) {
        if(value==null) return PROTOCOL_OPENAI;
        switch(value.trim()) {
            case PROTOCOL_OPENAI_RESPONSES: return PROTOCOL_OPENAI_RESPONSES;
            case PROTOCOL_ANTHROPIC: return PROTOCOL_ANTHROPIC;
            case PROTOCOL_GEMINI: return PROTOCOL_GEMINI;
            case PROTOCOL_OLLAMA: return PROTOCOL_OLLAMA;
            default: return PROTOCOL_OPENAI;
        }
    }
    static String protocolLabel(String protocol) {
        switch(normalizeProtocol(protocol)) {
            case PROTOCOL_OPENAI_RESPONSES: return "OpenAI Responses API";
            case PROTOCOL_ANTHROPIC: return "Anthropic Messages (Claude)";
            case PROTOCOL_GEMINI: return "Google Gemini API";
            case PROTOCOL_OLLAMA: return "Ollama 原生接口";
            default: return "OpenAI Chat Completions";
        }
    }
    static String protocolShortLabel(String protocol) {
        switch(normalizeProtocol(protocol)) {
            case PROTOCOL_OPENAI_RESPONSES: return "Responses";
            case PROTOCOL_ANTHROPIC: return "Anthropic";
            case PROTOCOL_GEMINI: return "Gemini";
            case PROTOCOL_OLLAMA: return "Ollama";
            default: return "OpenAI";
        }
    }
    static String protocolHint(String protocol) {
        switch(normalizeProtocol(protocol)) {
            case PROTOCOL_OPENAI_RESPONSES: return "例如 https://api.openai.com/v1";
            case PROTOCOL_ANTHROPIC: return "例如 https://api.anthropic.com/v1";
            case PROTOCOL_GEMINI: return "例如 https://generativelanguage.googleapis.com/v1beta";
            case PROTOCOL_OLLAMA: return "例如 http://127.0.0.1:11434";
            default: return "例如 https://api.openai.com/v1";
        }
    }
    static HttpUrl parseBase(String address,String httpApproval) {
        HttpUrl url=HttpUrl.parse(address==null?"":address.trim());
        if(url==null||!url.username().isEmpty()||!url.password().isEmpty()||url.query()!=null||url.fragment()!=null)
            throw new IllegalArgumentException("请输入无用户名、查询参数或片段的接口地址");
        if(!ServiceHttpConsent.allows(url,httpApproval))throw new IllegalArgumentException("请输入 HTTPS 地址，或确认开启「允许 HTTP」");
        return url;
    }
    private static HttpUrl resolveEndpoint(String protocol,HttpUrl url,String model) {
        String path=url.encodedPath().replaceAll("/+$","");
        switch(protocol) {
            case PROTOCOL_OPENAI_RESPONSES:
                if(path.isEmpty()) path="/v1/responses";
                else if(path.endsWith("/chat/completions")) path=path.substring(0,path.length()-"/chat/completions".length())+"/responses";
                else if(!path.endsWith("/responses")) path+="/responses";
                return url.newBuilder().encodedPath(path).build();
            case PROTOCOL_ANTHROPIC:
                if(path.isEmpty()) path="/v1/messages";
                else if(!path.endsWith("/messages")) path+="/messages";
                return url.newBuilder().encodedPath(path).build();
            case PROTOCOL_GEMINI:
                if(path.endsWith(":generateContent")) return url.newBuilder().encodedPath(path).build();
                if(path.isEmpty()) path="/v1beta";
                String encodedModel=encodePathSegment(model.startsWith("models/")?model.substring("models/".length()):model);
                if(path.endsWith("/models")) path+="/"+encodedModel+":generateContent";
                else path+="/models/"+encodedModel+":generateContent";
                return url.newBuilder().encodedPath(path).build();
            case PROTOCOL_OLLAMA:
                if(path.isEmpty()) path="/api/chat";
                else if(path.endsWith("/api")) path+="/chat";
                else if(!path.endsWith("/api/chat")) path+="/api/chat";
                return url.newBuilder().encodedPath(path).build();
            default:
                if(path.isEmpty()) path="/v1";
                if(!path.endsWith("/chat/completions")) path+="/chat/completions";
                return url.newBuilder().encodedPath(path).build();
        }
    }
    static HttpUrl modelsEndpoint(String address,String httpApproval) {
        return modelsEndpoint(PROTOCOL_OPENAI,address,httpApproval);
    }
    static HttpUrl modelsEndpoint(String protocol,String address,String httpApproval) {
        String p=normalizeProtocol(protocol);
        HttpUrl url=parseBase(address,httpApproval);
        String path=url.encodedPath().replaceAll("/+$","");
        switch(p) {
            case PROTOCOL_OPENAI_RESPONSES:
                if(path.isEmpty()) path="/v1/models";
                else if(path.endsWith("/responses")) path=path.substring(0,path.length()-"/responses".length())+"/models";
                else if(path.endsWith("/chat/completions")) path=path.substring(0,path.length()-"/chat/completions".length())+"/models";
                else if(!path.endsWith("/models")) path+="/models";
                return url.newBuilder().encodedPath(path).build();
            case PROTOCOL_ANTHROPIC:
                if(path.isEmpty()) path="/v1/models";
                else if(path.endsWith("/messages")) path=path.substring(0,path.length()-"/messages".length())+"/models";
                else if(!path.endsWith("/models")) path+="/models";
                return url.newBuilder().encodedPath(path).build();
            case PROTOCOL_GEMINI:
                int modelsIdx=path.indexOf("/models/");
                if(modelsIdx>=0) path=path.substring(0,modelsIdx)+"/models";
                else if(path.isEmpty()) path="/v1beta/models";
                else if(!path.endsWith("/models")) path+="/models";
                return url.newBuilder().encodedPath(path).build();
            case PROTOCOL_OLLAMA:
                if(path.isEmpty()) path="/api/tags";
                else if(path.endsWith("/api/chat")) path=path.substring(0,path.length()-"/api/chat".length())+"/api/tags";
                else if(path.endsWith("/api")) path+="/tags";
                else if(!path.endsWith("/api/tags")) path+="/api/tags";
                return url.newBuilder().encodedPath(path).build();
            default:
                if(path.isEmpty()) path="/v1/models";
                else if(path.endsWith("/chat/completions")) path=path.substring(0,path.length()-"/chat/completions".length())+"/models";
                else if(!path.endsWith("/models")) path+="/models";
                return url.newBuilder().encodedPath(path).build();
        }
    }
    private static String encodePathSegment(String value) {
        try { return URLEncoder.encode(value,StandardCharsets.UTF_8.name()).replace("+","%20"); }
        catch(Exception e) { return value; }
    }
    static String validateKey(String key) {
        String clean=key==null?"":key.trim();
        if(clean.length()>4096||clean.chars().anyMatch(c->c<33||c>126)) throw new IllegalArgumentException("API Key 不能包含空格、换行或非英文字符");
        return clean;
    }
    String origin() {return endpoint.host()+(endpoint.port()==443?"":":"+endpoint.port());}
}
