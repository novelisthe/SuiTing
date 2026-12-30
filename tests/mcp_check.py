"""Exercise the MCP server over stdio with an isolated inbox."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[1]
(root/"build").mkdir(exist_ok=True)
with tempfile.TemporaryDirectory(dir=root/"build") as box:
    with subprocess.Popen([sys.executable, "-I", str(root/"mcp/server.py")],
                          env=dict(os.environ, SUITING_INBOX=box), stdin=subprocess.PIPE,
                          stdout=subprocess.PIPE, text=True, encoding="utf8") as proc:
        def request(method, **params):
            msg = dict(jsonrpc="2.0", id=1, method=method, params=params)
            print(json.dumps(msg), file=proc.stdin, flush=True)
            return json.loads(proc.stdout.readline())["result"]
        def call(name, args):
            return request("tools/call", name=name, arguments=args)
        assert request("initialize")["protocolVersion"] == "2025-03-26"
        assert len(request("tools/list")["tools"]) == 3
        def ask(name, **args):
            r = call("suiting_" + name, args)
            assert not r.get("isError"), r
            return json.loads(r["content"][0]["text"])
        assert ask("sessions") == {"items": []}
        for n in range(2):
            start = 1790000000000 + n
            fixture = dict(schema="suiting.notes.v1", start=start, mode="class", lang="zh", secret="do not return",
                           notes=[{"at":start,"text":"下周交报告","kind":"summary"},
                                  {"at":start+10,"text":"周一","kind":"quick"}])
            (Path(box)/f"SuiTing-{start}.json").write_text(json.dumps(fixture),encoding="utf-8")
        (Path(box)/"SuiTing-1799999999999.json").write_text("{}",encoding="utf-8")
        assert len(ask("sessions")["items"]) == 2
        assert ask("notes", limit=1)["notes"][0]["text"]=="周一"
        assert ask("notes", offset=1)["session"]==str(start)
        assert len(ask("search", query="报告")["items"])==2
        assert "secret" not in str(ask("notes"))
        start += 1
        fixture=dict(schema="suiting.notes.v1",start=start,mode="listening",lang="zh",
                     notes=[{"at":start,"text":"B · The museum","kind":"answer","evidence":"not for export"}])
        (Path(box)/f"SuiTing-{start}.json").write_text(json.dumps(fixture),encoding="utf-8")
        assert ask("notes")["mode"]=="listening"
        assert "evidence" not in str(ask("notes"))
        assert ask("search",query="museum")["items"][0]["kind"]=="answer"
        for name,args in [("notes",{"session":"../path"}),("notes",{"path":"nonexistent"}),
                          ("search",{"query":""}),("notes",{"limit":True}),("start_mic",{})]:
            assert call("suiting_"+name,args)["isError"]
        print("MCP protocol passed: initialize, 3 tools, empty inbox, imports, paging, search, invalid arguments")
