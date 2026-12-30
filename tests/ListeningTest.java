package cn.bailong.suiting;

import org.json.*;
import java.util.*;
import java.io.IOException;
import okio.Buffer;
import okhttp3.Request;
import static cn.bailong.suiting.Cloud.json;

public class ListeningTest {
    private static final String passage="The bus usually leaves at eight. Today it will leave at nine because of the rain.";
    private static final String q1="When will the bus leave today?";
    private static final String q2="Why was the trip delayed?";
    private static final String choices="A. At eight. B. At nine. C. At ten.";
    private static JSONObject answer(String q,String a,String choice,String evidence) {
        return json("question",q,"answer",a,"choice",choice,"evidence",evidence);
    }
    private static String reply(JSONObject... answers) {
        JSONArray rows=new JSONArray();
        for(JSONObject a:answers) rows.put(a);
        return json("answers",rows).toString();
    }
    private static void endings() {
        Listening a=new Listening(1600);
        String[] cues={"听力考试结束","英 语 听 力 测 试 到 此 结 束。","听力部分结束了，请把答案填到答题卡上。",
            "听力理解部分到此结束，谢谢各位。","本次英语听力考试现在正式结束！","听力考试，到这里结束。",
            "各位考生请注意，听力考试已全部结束。","听力录音播放完毕。","听力到此结束！","听力结束。",
            "听力测试到此为止。","听力录音播放结束。","现在，听力部分到此结束。","至此，听力考试全部结束。",
            "That is the end of the listening section of the test.",
            "This is the end of the listening test.","THE LISTENING TEST IS NOW OVER!",
            "This concludes the listening comprehension section. Please stop writing.",
            "That's the end of the listening part.","That’s the end of the English listening exam.",
            "The listening section has ended.","This is the end of the listening comprehension."};
        for(String cue:cues){
            assert a.endOffset(cue,0)==0:cue;
            assert a.endOffset(q1+" "+cue,0)==q1.length():cue;
        }
        for(String text:new String[]{"听力考试结束后，请停笔。","听力考试结束了吗？","听力将在十分钟后结束。","听力考试还没结束。",
            "听力考试即将结束。","听力考试结束前不要离场。","听力第一节结束。","第一部分听力结束。","请在听力考试结束时交卷。",
            "如果听到“听力考试结束”，请停笔。","他说听力考试结束了。","对话到此结束。","本次考试结束。",
            "This is the end of Section A.","This is the end of the listening section A.",
            "When the listening test is over, please leave.","Is the listening test over?",
            "The listening test is not over.","The listening test is over in five minutes.",
            "The listening test is over?","This is the end of the conversation."})
            assert a.endOffset(text,0)<0:text;
        a.add("听力考试。",0);
        assert a.endOffset("到此结束。",6001)<0;
        a.next();assert a.endOffset("到此结束。",7000)<0;
        a.add(q1+" This is the end",7100);a.add("of the listening",7200);
        assert a.endOffset("test.",7300)==0;
        assert a.begin().fresh.trim().equals(q1);
        a.next();a.add("听力考试。",8000);
        assert a.endOffset("到此结束。",8800)==0 && !a.ready(9000,true);
        a.next();a.add("听力考试",10000);a.resetBoundary();
        assert a.endOffset("到此结束",10100)<0;
        System.out.println("Listening endings passed: Chinese/English, split ASR, reset, embedded final question, negative controls.");
    }
    public static void run() throws Exception {
        endings();
        JSONObject bus=answer(q1,"B. At nine · 九点","B","it will leave at nine");
        JSONObject rain=answer(q2,"Because of the rain · 因为下雨","A","because of the rain");
        Listening a=new Listening(1600);
        a.add(passage,0);
        assert !a.ready(8000,false);
        a.add(q1,8200);
        assert !a.ready(9799,false);
        a.speech(true,9600);
        assert !a.ready(11000,false);
        a.add(choices,12000);
        assert !a.ready(13599,false);
        assert a.ready(13600,false);
        Listening.Window first=a.begin();
        assert first.input().contains(passage);
        Cloud cloud=new Cloud("ws-example","fixture-secret");
        Request r=cloud.answerRequest(first.input());
        Buffer data=new Buffer();r.body().writeTo(data);
        JSONObject body=new JSONObject(data.readUtf8());
        assert !body.getBoolean("enable_thinking") && body.getJSONObject("response_format").getString("type").equals("json_object");
        assert body.getJSONArray("messages").getJSONObject(1).getString("content").equals(first.input());
        List<Listening.Answer> result=a.complete(first,reply(bus,bus));
        assert result.size()==1 && result.get(0).brief().equals("B · At nine · 九点");
        a.add(q2,20000);
        Listening.Window second=a.begin();
        assert second.previous.contains(passage) && second.fresh.equals(q2);
        result=a.complete(second,reply(bus,rain));
        assert result.size()==1 && result.get(0).choice.isEmpty();
        a.add(q2,26000);
        assert a.complete(a.begin(),reply(rain)).isEmpty();
        a.next();
        a.add(q1,29000);
        Listening.Window empty=a.begin();
        assert !empty.input().contains(passage) && a.complete(empty,reply(bus)).isEmpty();
        assert a.passage==2;
        a.next();
        a.add(passage,30000);
        a.add(q1+" "+q2,31000);
        result=a.complete(a.begin(),reply(bus,rain));
        assert result.size()==2 && result.get(0).brief().equals("At nine · 九点") && result.get(1).choice.isEmpty();
        a.add("A. Because of rain. B. There was a strike.",33500);
        assert a.complete(a.begin(),reply(rain)).get(0).choice.equals("A");
        a.next();
        a.add("Can you help me? Yes, of course.",41000);
        assert a.complete(a.begin(),reply()).isEmpty();
        a.add(passage,42000);a.add(q1,43000);
        assert a.complete(a.begin(),reply(answer(q1,"At six","","left at six"),answer(q2,"Rain","","rain"))).isEmpty();
        a.ask();
        assert a.ready(43000,false);
        assert a.complete(a.begin(),reply(bus)).size()==1;
        a.next();a.add(passage,44000);a.add(q1,45000);
        try {a.complete(a.begin(),"junk");throw new AssertionError();}catch(IOException expected){}
        Listening manual=new Listening(0);
        manual.add(passage,0);manual.add(q1,1000);
        assert !manual.ready(200000,false) && manual.ready(200000,true);
        manual.ask();
        assert manual.ready(1000,false);
        assert manual.complete(manual.begin(),reply(bus)).size()==1;
        assert !manual.ready(1000,true);
        manual.next();
        manual.add(passage+" "+q1+" "+q2+" A. Rain. B. Traffic.",5000);
        result=manual.complete(manual.begin(),reply(answer(q1,"B · At nine","B","at nine"),rain));
        assert result.size()==2 && result.get(0).brief().equals("At nine") && result.get(1).choice.equals("A");
        manual.next();
        manual.add(passage+" "+q1+" "+choices,5500);
        assert manual.complete(manual.begin(),reply(answer("When will the bus leave today","At nine","B","at nine"))).get(0).choice.equals("B");
        manual.next();
        manual.add(passage,5600);manual.add("When will the",5700);manual.add("bus leave today?",5800);
        manual.add("Option A, at eight. Option B, at nine. Option C, at ten.",5900);
        assert manual.complete(manual.begin(),reply(bus)).get(0).choice.equals("B");
        for(int i=0;i<1500;i++) manual.add(passage,200000+i);
        assert manual.trimmed && manual.begin().input().length()<20000;
        System.out.println("Listening tests passed: cue timing, conversation, questions, passage reset, delayed choices, dedup, proof checks, retry, manual, context limit.");
    }
}
