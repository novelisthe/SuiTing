package cn.bailong.suiting;

import java.util.*;
import org.json.*;
import okhttp3.*;
import okio.Buffer;
import static cn.bailong.suiting.Cloud.json;

public final class StreamTest implements Stream.Output {
    List<String> finalLines=new ArrayList<>(), partial=new ArrayList<>();
    Map<String,String> links=new HashMap<>();
    public void text(String kind,String id,String src,String text,boolean last) {
        (last?finalLines:partial).add(kind+" "+id+" "+src+" "+text);
    }
    public void pair(String id,String src) { links.put(id,src); }
    static void cloud() throws Exception {
        Cloud c=new Cloud("ws-test","test-token-x");
        Request live=c.liveRequest();
        assert live.url().toString().equals("https://ws-test.cn-beijing.maas.aliyuncs.com/api-ws/v1/realtime?model=qwen3.8-livetranslate-flash-realtime");
        assert live.header("Authorization").equals("Bearer test-token-x");
        String base = "ws-test.cn-beijing.maas.aliyuncs.com";
        for (String input:new String[]{"ws-test",base,"  HTTPS://"+base.toUpperCase(Locale.ROOT)+"/compatible-mode/v1/  ",
                base+"/api/v1","wss://"+base+"/api-ws/v1/realtime?model=example",
                "https://"+base+":443/compatible-mode/v1/chat/completions"}) {
            Cloud parsed=new Cloud(input,"dummy-secret");
            assert parsed.liveRequest().url().equals(live.url());
            assert parsed.summaryRequest("测试",false).url().equals(c.summaryRequest("测试",false).url());
        }
        String space="llm-0123456789abcdef";
        String host=space+".cn-beijing.maas.aliyuncs.com";
        for(String value:new String[]{space,host,"https://"+host+"/compatible-mode/v1",
                "wss://"+host+"/api-ws/v1/realtime?model="+Cloud.LIVE,
                "https://bailian.console.aliyun.com/?workspaceId="+space+"#/home",
                "https://bailian.console.aliyun.com/cn-beijing#/app?workspace_id="+space}) {
            assert Cloud.workspaceId(value).equals(space);
        }
        assert Cloud.workspaceId("https://ws-example12345678901234.cn-beijing.maas.aliyuncs.com/compatible-mode/v1")
            .equals("ws-example12345678901234");
        for(String invalid:new String[]{"ws-some.cn","bad/path","@foo","ws-\nfoo","xxx?key","",
                "http://"+host,"https://"+host+".example.org","https://"+host+"@example.org",
                "https://example.org@"+host,"https://"+host+":8443","wss://"+host.replace("cn-beijing","ap-southeast-1"),
                "https://nested."+host, "https://bailian.console.aliyun.com/?tab=api",
                "https://bailian.console.aliyun.com/?workspaceId=ws-one#/?workspaceId=ws-two",
                "https://dashscope.aliyuncs.com/compatible-mode/v1","sk-fixture","trial.cn-beijing.maas.aliyuncs.com"}) {
            try { new Cloud(invalid,"dummy-secret"); throw new AssertionError(); }
            catch(IllegalArgumentException ok) {}
        }
        JSONObject cfg=new JSONObject(Cloud.session("zh",false)).getJSONObject("session");
        assert cfg.getJSONArray("output_modalities").toString().equals("[\"text\"]");
        assert cfg.getJSONObject("audio").getJSONObject("input").getJSONObject("turn_detection").getInt("silence_duration_ms")==320;
        assert cfg.getJSONObject("translation").getString("language").equals("zh");
        Request request=c.summaryRequest("周五下午实验课",true);
        Buffer b=new Buffer(); request.body().writeTo(b);
        JSONObject body=new JSONObject(b.readUtf8());
        assert !body.getBoolean("enable_thinking");
        assert body.getJSONArray("messages").getJSONObject(1).getString("content").equals("周五下午实验课");
        assert !body.toString().contains("test-token-x");
        String result=json("choices",new JSONArray().put(json("message",json("content","周五\n上课")))).toString();
        Response ok=new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("ok")
            .body(ResponseBody.create(result,MediaType.get("application/json"))).build();
        assert Cloud.readSummary(ok).equals("周五 上课");
        try { Cloud.readSummary(ok.newBuilder().code(401).build()); throw new AssertionError(); }
        catch(java.io.IOException exc) { assert exc.getMessage().contains("鉴权"); }
    }
    void transcript(){
        Stream s=new Stream(this);
        String asr="conversation.item.input_audio_transcription.";
        s.event(json("type","response.text.delta","item_id","b","delta","第","response_id","r"));
        s.event(json("type",asr+"delta","item_id","a","delta","The "));
        s.event(json("type","conversation.item.created","previous_item_id","a","item",json("id","b","role","assistant")));
        s.event(json("type","response.text.delta","item_id","b","delta","一","response_id","r"));
        s.event(json("type","response.text.done","item_id","b","text","第一句。"));
        s.event(json("type","response.text.done","item_id","b","text","重复"));
        s.event(json("type",asr+"completed","item_id","a","transcript","The first sentence."));
        s.event(json("type","response.done","response",json("id","r","status","completed")));
        assert partial.get(2).equals("translation b a 第一");
        assert finalLines.size()==2 && finalLines.get(0).equals("translation b a 第一句。");
        assert finalLines.get(1).equals("source a a The first sentence.");
        JSONObject item=json("role","assistant","id","c","content",new JSONArray().put(json("type","text","text","新句子")));
        s.event(json("type","response.done","response",json("id","r2","output",new JSONArray().put(item))));
        s.event(json("type","conversation.item.created","previous_item_id","d","item",item));
        assert links.get("c").equals("d");
        s.event(json("type","response.text.delta","item_id","e","response_id","re","delta","独立"));
        s.event(json("type","response.done","response",json("id","re")));
        s.event(json("type","response.text.delta","item_id","f","delta","末句"));
        s.event(json("type",asr+"delta","item_id","g","delta","End"));
        s.event(json("type","session.finished"));
        assert finalLines.size()==6:finalLines;
        assert finalLines.get(3).endsWith("独立") && finalLines.get(4).endsWith("末句");
        assert finalLines.get(5).endsWith("End");
        Stream afterDisconnect=new Stream(this);
        afterDisconnect.event(json("type","response.text.done","item_id","b","text","重新连接"));
        assert finalLines.size()==7;
    }
    static void batching(){
        Stream.Batch b=new Stream.Batch(20,false);
        b.add("first",200);b.add("second",4000);
        assert !b.ready(20199) && b.ready(20200);
        assert b.take().equals("first\nsecond") && b.empty();
        assert !b.straight("你好");
        Stream.Batch immediate=new Stream.Batch(0,true);
        immediate.add("你好",4);
        assert immediate.ready(4) && immediate.straight(immediate.take());
        assert !immediate.straight("a\nb");
        assert Stream.clip("你🐉好呀",3).equals("你🐉…");
        for(int i=0;i<2000;i++) b.add("课堂内容",5000);
        assert b.ready(5000);
    }
    public static void main(String[] args) throws Exception {
        cloud(); new StreamTest().transcript(); batching();
        ListeningTest.run();
        System.out.println("Stream replay, pairing, dedup, session tail, cloud request/response, timing and UTF-8 passed.");
    }
}
