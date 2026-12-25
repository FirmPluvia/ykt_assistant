package com.ykt.assistant;

import org.json.JSONObject;

/** One immutable, classroom-bound location target. Coordinate halves never cross sources. */
final class LocationCheckin {
    static final class Point {
        final double lat,lng;
        Point(double lat,double lng) { this.lat=lat; this.lng=lng; }
        boolean same(Point p) { return p!=null&&Double.compare(lat,p.lat)==0&&Double.compare(lng,p.lng)==0; }
    }
    final String lesson,address,sessionId,reason;
    final int round;
    final boolean signed,submitted,wouldBeLate,pastOfficialEnd;
    final Boolean needed,canSign;
    final Point point;
    final Double radius;
    private LocationCheckin(String lesson,int round,boolean signed,Boolean needed,Boolean canSign,String reason,boolean wouldBeLate,boolean pastOfficialEnd,Point point,Double radius,String address,String sessionId,boolean submitted) {
        this.lesson=lesson; this.round=round; this.signed=signed; this.needed=needed; this.canSign=canSign; this.reason=reason;
        this.wouldBeLate=wouldBeLate; this.pastOfficialEnd=pastOfficialEnd; this.point=point; this.radius=radius; this.address=address; this.sessionId=sessionId; this.submitted=submitted;
    }
    static JSONObject data(JSONObject raw) { JSONObject wrapped=raw.optJSONObject("data"); return wrapped==null?raw:wrapped; }
    static LocationCheckin parse(JSONObject raw,JSONObject event,String lesson,int round,boolean submitted) {
        JSONObject d=data(raw),session=d.optJSONObject("session"); Point point=pair(session,"centerLat","centerLng"); if(point==null) point=pair(d,"lat","lng"); if(point==null) point=pair(event,"centerLat","centerLng");
        Double radius=firstPositive(session,d,event,"radiusM","radius","range","distance");
        String address=firstText(d,"address",session,"locationName",session,"address",event,"locationName",event,"address");
        String id=text(session,"id"); if(id.isEmpty()) id=text(d,"sessionId");
        if(id.isEmpty()&&session!=null) { String start=text(session,"startMs"),ver=text(session,"version"); if(!start.isEmpty()||!ver.isEmpty()) id=start+":"+ver; }
        return new LocationCheckin(lesson,round,Boolean.TRUE.equals(flag(d,"signed")),flag(d,"needLocationSignIn"),flag(d,"canSign"),text(d,"reason"),Boolean.TRUE.equals(flag(d,"wouldBeLate")),Boolean.TRUE.equals(flag(d,"pastOfficialEnd")),point,radius,address,id,submitted);
    }
    double effectiveRadius() { return radius!=null?radius:LocationCoordinates.RANDOM_RADIUS_METRES; }
    LocationCheckin submitted(boolean value) { return new LocationCheckin(lesson,round,signed,needed,canSign,reason,wouldBeLate,pastOfficialEnd,point,radius,address,sessionId,value); }
    boolean sameTarget(LocationCheckin other) { return other!=null&&lesson.equals(other.lesson)&&round==other.round&&sessionId.equals(other.sessionId)&&point!=null&&point.same(other.point); }
    String key() { return lesson+"|"+round+"|"+sessionId+"|"+(point==null?"":point.lat+","+point.lng); }
    void requireAvailable() throws RainApi.Failure {
        if(needed==null) throw new RainApi.Failure("服务端未返回有效的位置签到状态，请重新查询",502);
        if(!needed) throw new RainApi.Failure("本轮位置签到尚未开始或已经结束",409);
        if(Boolean.FALSE.equals(canSign)) throw new RainApi.Failure(reason.isEmpty()?"当前不满足位置签到条件":"当前无法位置签到："+reason,409);
        if(point==null) throw new RainApi.Failure("服务端未提供有效的签到位置，请刷新课堂后重试",422);
    }
    private static String firstText(Object... pairs) { for(int i=0;i+1<pairs.length;i+=2) { String v=text((JSONObject)pairs[i],(String)pairs[i+1]); if(!v.isEmpty()) return v; } return ""; }
    private static String text(JSONObject d,String key) { if(d==null||d.isNull(key)) return ""; Object value=d.opt(key); return value instanceof String||value instanceof Number?String.valueOf(value).trim():""; }
    private static Boolean flag(JSONObject d,String key) { Object v=d.opt(key); if(Boolean.TRUE.equals(v)||"true".equalsIgnoreCase(String.valueOf(v))||"1".equals(String.valueOf(v))) return true; if(Boolean.FALSE.equals(v)||"false".equalsIgnoreCase(String.valueOf(v))||"0".equals(String.valueOf(v))) return false; return null; }
    private static Double number(Object value) { if(!(value instanceof String||value instanceof Number)) return null; try { double n=Double.parseDouble(String.valueOf(value).trim()); return Double.isFinite(n)?n:null; } catch(Exception e) { return null; } }
    private static Double firstPositive(JSONObject session,JSONObject data,JSONObject event,String... keys) {
        for(String key:keys) for(JSONObject src:new JSONObject[]{session,data,event}) { Double n=src==null?null:number(src.opt(key)); if(n!=null&&n>0) return n; }
        return null;
    }
    private static Point pair(JSONObject d,String latKey,String lngKey) { if(d==null) return null; Double lat=number(d.opt(latKey)),lng=number(d.opt(lngKey)); return lat!=null&&lng!=null&&Math.abs(lat)<=90&&Math.abs(lng)<=180?new Point(lat,lng):null; }
}
