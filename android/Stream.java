package cn.bailong.suiting;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.LinkedHashMap;
import java.util.Map;

/** One instance per WebSocket. Input and output IDs belong to different namespaces. */
final class Stream {
    interface Output {
        void text(String kind, String id, String sourceId, String text, boolean done);
        void pair(String translationId, String sourceId);
    }
    private final Output out;
    private final Map<String,String> sources = bounded(), targets = bounded(), links = bounded(), done = bounded();
    private final Map<String,String> responseIds = bounded();
    private static Map<String,String> bounded() {
        return new LinkedHashMap<String,String>() {
            protected boolean removeEldestEntry(Map.Entry<String,String> e) { return size()>512; }
        };
    }
    Stream(Output output) { out = output; }

    void event(JSONObject e) {
        String type = e.optString("type"), id = e.optString("item_id");
        switch(type) {
            case "conversation.item.created":
                JSONObject item = e.optJSONObject("item");
                if(item==null || !"assistant".equals(item.optString("role")) || e.isNull("previous_item_id")) break;
                String prev = e.optString("previous_item_id");
                String tid = item.optString("id");
                if(!prev.isEmpty() && !tid.isEmpty()) {
                    links.put(tid,prev);
                    out.pair(tid,prev);
                }
                break;
            case "conversation.item.input_audio_transcription.delta":
                update(false,id,e.optString("delta"),false); break;
            case "conversation.item.input_audio_transcription.completed":
                update(false,id,e.optString("transcript"),true); break;
            case "response.text.delta":
                responseIds.put(e.optString("response_id"),id);
                update(true,id,e.optString("delta"),false); break;
            case "response.text.done":
                update(true,id,e.optString("text"),true); break;
            case "response.output_item.done":
                completeItem(e.optJSONObject("item")); break;
            case "response.done":
                JSONObject response = e.optJSONObject("response");
                if(response==null || !"completed".equals(response.optString("status","completed"))) break;
                JSONArray items = response.optJSONArray("output");
                if(items!=null) for(int i=0;i<items.length();i++) completeItem(items.optJSONObject(i));
                String responseKey = responseIds.remove(response.optString("id"));
                if(responseKey!=null) update(true,responseKey,"",true);
                break;
            case "session.finished":
                for(String key : targets.keySet().toArray(new String[0])) update(true,key,"",true);
                for(String key : sources.keySet().toArray(new String[0])) update(false,key,"",true);
                break;
        }
    }

    private void completeItem(JSONObject item) {
        if(item==null || !"assistant".equals(item.optString("role","assistant"))
                || !"completed".equals(item.optString("status","completed"))) return;
        JSONArray parts = item.optJSONArray("content");
        StringBuilder text = new StringBuilder();
        if(parts!=null) for(int i=0;i<parts.length();i++) {
            JSONObject p = parts.optJSONObject(i);
            if(p!=null) text.append(p.optString("text",p.optString("transcript")));
        }
        update(true,item.optString("id"),text.toString(),true);
    }
    private void update(boolean tr, String id, String value, boolean last) {
        String kind = tr?"translation":"source", token=kind+id;
        if(id.isEmpty() || done.containsKey(token)) return;
        Map<String,String> buffer = tr?targets:sources;
        String old = buffer.getOrDefault(id,"");
        String text = last ? (value.trim().isEmpty()?old:value).trim() : old+value;
        if(text.isEmpty()) return;
        if(last) { buffer.remove(id); done.put(token,"1"); }
        else buffer.put(id,text);
        out.text(kind,id,tr?links.getOrDefault(id,""):id,text,last);
    }
    static String clip(String s,int length) {
        if(s.codePointCount(0,s.length())<=length) return s;
        return s.substring(0,s.offsetByCodePoints(0,length-1))+"…";
    }

    static final class Batch {
        private final StringBuilder pending = new StringBuilder();
        private long due = Long.MAX_VALUE;
        private final int window;
        private final boolean direct;
        Batch(int seconds, boolean quick) { window = seconds*1000; direct=quick; }
        void add(String line,long now) {
            if(pending.length()==0) due=now+window;
            else pending.append('\n');
            pending.append(line);
            if(pending.length()>=1400) due=now;
        }
        boolean ready(long now) { return now>=due && pending.length()>0; }
        boolean empty() { return pending.length()==0; }
        boolean straight(String s) { return direct && !s.contains("\n") && s.codePointCount(0,s.length())<=42; }
        String take() {
            String s=pending.toString();
            pending.setLength(0); due=Long.MAX_VALUE;
            return s;
        }
    }
}
