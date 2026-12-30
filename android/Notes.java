package cn.bailong.suiting;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import org.json.JSONArray;
import org.json.JSONObject;

final class Notes extends SQLiteOpenHelper {
    private static Notes db;
    static synchronized Notes get(Context c) {
        if(db==null) db=new Notes(c.getApplicationContext());
        return db;
    }
    private Notes(Context c) { super(c,"notes.db",null,1); }
    public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE sessions(id INTEGER PRIMARY KEY, mode TEXT, lang TEXT, end INTEGER)");
        d.execSQL("CREATE TABLE lines(seq INTEGER PRIMARY KEY, session INTEGER, stamp INTEGER, kind TEXT, item TEXT, src TEXT, body TEXT, UNIQUE(session,kind,item))");
    }
    public void onUpgrade(SQLiteDatabase d,int old,int now) { throw new IllegalStateException(); }
    void start(long id,String mode,String lang) {
        getWritableDatabase().execSQL("INSERT INTO sessions VALUES(?,?,?,0)",new Object[]{id,mode,lang});
    }
    void finish(long id) {
        SQLiteDatabase d=getWritableDatabase();
        d.execSQL("UPDATE sessions SET end=? WHERE id=?",new Object[]{System.currentTimeMillis(),id});
        d.execSQL("DELETE FROM sessions WHERE id=? AND NOT EXISTS(SELECT 1 FROM lines WHERE session=?)",new Object[]{id,id});
    }
    void save(long id,String kind,String item,String src,String text) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO lines (session,stamp,kind,item,src,body) VALUES(?,?,?,?,?,?)",
            new Object[]{id,System.currentTimeMillis(),kind,item,src,text});
    }
    void pair(long id,String target,String source) {
        getWritableDatabase().execSQL("UPDATE lines SET src=? WHERE session=? AND kind='translation' AND item=? AND src=''",
            new Object[]{source,id,target});
    }
    void delete(long id) {
        SQLiteDatabase d=getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("lines","session=?",new String[]{""+id});
            d.delete("sessions","id=?",new String[]{""+id});
            d.setTransactionSuccessful();
        } finally { d.endTransaction(); }
    }
    JSONArray list() {
        JSONArray a=new JSONArray();
        String sql="SELECT id,mode,lang,end, (SELECT body FROM lines WHERE session=id AND kind IN ('summary','quick','excerpt','answer') ORDER BY seq DESC LIMIT 1) FROM sessions ORDER BY id DESC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,null)) {
            while(c.moveToNext()) a.put(Cloud.json("id",c.getLong(0),"mode",c.getString(1),"lang",c.getString(2),
                "end",c.getLong(3),"preview",c.isNull(4)?"":c.getString(4)));
        }
        return a;
    }
    JSONArray lines(long id,boolean notesOnly) {
        JSONArray rows=new JSONArray();
        String sql="SELECT stamp,kind,src,body FROM lines WHERE session=? "+
            (notesOnly?"AND kind IN ('quick','summary','excerpt','answer') ":"")+"ORDER BY seq";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{""+id})) {
            while(c.moveToNext()){
                String kind=c.getString(1);
                JSONObject row=Cloud.json("at",c.getLong(0),"kind",kind,"text",c.getString(3));
                if(!notesOnly && !c.getString(2).isEmpty()) {
                    try { row.put("sourceId",c.getString(2)); } catch(Exception e) { throw new IllegalStateException(); }
                }
                rows.put(row);
            }
        }
        return rows;
    }
    String export(long id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT mode,lang,end FROM sessions WHERE id=?",new String[]{""+id})) {
            if(!c.moveToFirst()) throw new IllegalStateException();
            JSONArray rows=lines(id,true);
            if(rows.length()==0) throw new IllegalStateException();
            return Cloud.json("schema","suiting.notes.v1","start",id,"end",c.getLong(2),
                "mode",c.getString(0),"lang",c.getString(1),"notes",rows).toString();
        }
    }
}
