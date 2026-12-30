'use strict';
const $=id=>document.getElementById(id), bind=(id,fn)=>$(id).onclick=fn;
function show(id,yes){$(id).hidden=!yes}
function set(id,text){if($(id).textContent!==text)$(id).textContent=text}
function node(tag,cls,text){const n=document.createElement(tag);n.className=cls;if(text!=null)n.textContent=text;return n}
let page="home", cfg={}, active=false, current={}, scenario='talk', quick=true, seconds=20, waitMs=1600;
const modes={talk:'日常交流',class:'课堂学习',listening:'英语听力'};
const internal={id:0,name:'手机内置麦克风'};
let input=internal;
let useShutter=false;
let lastPage='home', selected, lines=[], short=true, entries=[], shown=0, noteTimer, readyAt=0;
const kinds={source:'原文',translation:'译文',quick:'即时译文',summary:'AI 摘要',excerpt:'片段摘录',answer:'听力参考'};
const pad=n=>String(n).padStart(2,'0');
function duration(ms){const t=Math.max(0,Math.floor(ms/1000));return (t>=3600?pad(Math.floor(t/3600))+':':'')+pad(Math.floor(t/60)%60)+':'+pad(t%60)}
function localTime(ms,day=false){const d=new Date(ms);return (day?(d.getMonth()+1)+' 月 '+d.getDate()+' 日　':'')+pad(d.getHours())+':'+pad(d.getMinutes())}
function toast(t){clearTimeout(noteTimer);set('toast',t);show('toast',true);noteTimer=setTimeout(()=>show('toast',false),3200)}
function confirmAction(title,desc,ok,yes){
 set('question',title);set('explain',desc);set('yes',yes||'确认');
 $('confirm').showModal();
 bind('no',()=>$('confirm').close());
 bind('yes',()=>{$('confirm').close();ok()});
}
function go(name){
 if(page==='settings')$('key').value='';
 page=name;
 for(const id of ['home','settings','historyPage','detail']) show(id,id===page);
 if(page==='settings') refresh(true);
 if(page==='historyPage') list();
 if(page==='home') refresh(false);
 window.scrollTo(0,0); poll();
}
function back(){
 if($('inputPicker').open){$('inputPicker').close();return true}
 if($('confirm').open){$('confirm').close();return true}
 if($('remotePanel').open){closeRemotePanel();return true}
 if(page==='home') return false;
 go(page==='detail'?lastPage:'home');return true;
}
document.querySelectorAll('.go').forEach(b=>b.onclick=back);
function refresh(form){
 cfg=JSON.parse(Phone.settings());
 show('keyBanner',!cfg.ready);
 if(form){
  $('ws').value=cfg.ws;$('key').value='';$('remember').checked=cfg.remember;
  workspaceInput();
  set('savedState',!cfg.ready?'尚未配置':cfg.remember?'已用系统密钥库加密保存':'密钥仅留在当前进程，进程退出后需重填');
  show('forget',cfg.ready);
 }
}
function workspaceInput(){
 const box=$('ws'),raw=box.value.trim();
 box.style.height='auto';box.style.height=(box.scrollHeight+2)+'px';
 const result=raw?JSON.parse(Phone.workspaceInfo(raw)):{};
 const same=cfg.ready&&result.id===cfg.ws;
 $('key').placeholder=same?'已设置，留空沿用':'粘贴该空间的 API Key';
 $('wsHelp').classList.toggle('invalid',!!result.error);
 box.setAttribute('aria-invalid',String(!!result.error));
 set('wsHelp',result.error||(!raw?'可从百炼「业务空间管理」复制北京空间的 API Host。':
  '空间 ID 为 '+result.id+(cfg.ready&&!same?'。切换空间需重填密钥。':'。保存后仅显示 ID。')));
 return result;
}
$('ws').oninput=workspaceInput;
function mode(name){
 scenario=modes[name]?name:'talk';
 const practice=scenario==='listening',lecture=scenario==='class';
 for(const key of Object.keys(modes))$(key+'Btn').classList.toggle('chosen',key===scenario);
 show('languageChoice',!practice);show('listeningLang',practice);
 show('practiceGuide',practice);show('questionStatus',practice);show('nextPassage',practice);
 $('running').classList.toggle('practice',practice);
 set('digest',practice?'立即作答':'立即总结');
 $('interval').setAttribute('aria-label',practice?'答题时机':'手表速记方式');
 const opts=practice?[[1600,'自动作答'],[3600,'等读选项'],[0,'手动作答']]:
  lecture?[[10,'10 秒摘要'],[20,'20 秒摘要'],[30,'30 秒摘要'],[60,'60 秒摘要']]:[[1,'短句直达'],[0,'逐段摘要']];
 $('interval').replaceChildren(...opts.map(([n,s])=>new Option(s,n)));
 $('interval').value=String(practice?waitMs:lecture?seconds:+quick);
}
function storePrefs(){Phone.prefs(scenario,$('lang').value,seconds,quick,waitMs)}
for(const key of Object.keys(modes))bind(key+'Btn',()=>{mode(key);storePrefs();poll()});
$('lang').onchange=storePrefs;
$('interval').onchange=()=>{
 if(scenario==='listening')waitMs=Number($('interval').value);
 else if(scenario==='class')seconds=Number($('interval').value);else quick=$('interval').value==='1';
 storePrefs();poll();
};
function setup(){go('settings')}
bind('connectBtn',setup);bind('setupBtn',setup);bind('historyBtn',()=>go('historyPage'));
bind('guide',()=>{setup();$('help').scrollIntoView()});
for(const id of ['test','test2'])bind(id,()=>Phone.notifyTest());
bind('options',()=>Phone.options(true));bind('system',()=>Phone.options(false));
function save(){
 const result=workspaceInput();
 if(!result.id){$('ws').focus();toast(result.error||'请填写业务空间地址或 ID');return false}
 const err=Phone.save($('ws').value,$('key').value,$('remember').checked);
 if(err){toast(err);return false}
 refresh(true);return true;
}
bind('save',()=>{if(save()){go('home');toast('已保存百炼配置')}});
bind('forget',()=>confirmAction('清除密钥？','手机上的听写记录会保留。',()=>{Phone.forget();refresh(true)}));
bind('check',()=>{
 const result=workspaceInput();
 if(result.error){toast(result.error);return}
 if(!cfg.ready || $('key').value || cfg.ws!==result.id){toast('请先保存当前配置');return}
 Phone.probeCloud();poll();
});
bind('digest',()=>{Phone.control(false);if(scenario!=='listening')toast('已请求整理最新完整句子')});
bind('nextPassage',()=>confirmAction('开始下一篇？','保留历史记录，清空当前答题上下文并取消正在生成的答案。麦克风继续收音。',()=>Phone.nextPassage(),'下一篇'));
function devices(){
 const list=JSON.parse(Phone.inputs()),box=$('devices');
 box.replaceChildren();
 for(const d of [internal,...list.devices]){
  const btn=node('button','device',d.name);
  const selected=d.id===input.id&&d.name===input.name;
  if(selected)btn.classList.add('selected');
  btn.append(node('small','',selected?'已选':d.id?'蓝牙通话':'手机'));
  btn.onclick=()=>{
   input=d;set('deviceLabel',d.name);$('inputPicker').close();
   if(d.id)toast('蓝牙输入为实验功能，未确认设备时会停止收音');
  };
  box.append(btn);
 }
 set('inputHelp',list.error||(list.devices.length?'蓝牙通话输入仅本次打开应用有效。若连接中断，不会自动改用手机。':'未发现蓝牙通话设备。请检查手表的蓝牙通话连接后刷新。若仍没有手表，请用手机收音。'));
}
bind('chooseInput',()=>{devices();$('inputPicker').showModal()});
bind('reloadInputs',devices);
bind('closeInputs',()=>$('inputPicker').close());
function launchSession(standby,shutter=false){
 if(active||Date.now()<readyAt)return false;
 if(!cfg.ready){setup();return false}
 if(input.id&&!JSON.parse(Phone.inputs()).devices.some(d=>d.id===input.id&&d.name===input.name)){
  toast('原蓝牙设备不可用，请重新选择收音设备');return false;
 }
 readyAt=Date.now()+1000;
 Phone.start(scenario,scenario==='listening'?'zh':$('lang').value,seconds,quick,waitMs,standby,input.id,input.name,shutter);
 return true;
}
function remoteTab(shutter){
 useShutter=shutter;Phone.testRemote('off');
 $('musicTab').classList.toggle('chosen',!shutter);$('shutterTab').classList.toggle('chosen',shutter);
 show('musicIntro',!shutter);show('shutterIntro',shutter);
 set('testKey',shutter?'试按快门':'试按音乐键');
 trialResult({});
}
function trialResult(s){
 set('trialMessage',s.trialText||'试键限时 60 秒，不开麦、不联网');
 $('trialMessage').classList.toggle('ok',!!s.trialReady);
 $('armNext').disabled=useShutter&&!s.trialReady;
 set('armNext',cfg.ready?'开启待命':'去配置');
}
function closeRemotePanel(){$('remotePanel').close();Phone.testRemote('off')}
bind('closeRemote',closeRemotePanel);
$('remotePanel').oncancel=e=>{e.preventDefault();closeRemotePanel()};
bind('musicTab',()=>remoteTab(false));bind('shutterTab',()=>remoteTab(true));
bind('testKey',()=>{trialResult({trialText:'正在准备试键…'});Phone.testRemote(useShutter?'shutter':'music')});
bind('armBtn',()=>{
 remoteTab(true);$('remotePanel').showModal();
});
bind('armNext',()=>{
 if(!cfg.ready){closeRemotePanel();setup();return}
 const detail=useShutter?'请确认试按来自手表。手机亮屏、随听在前台时，短按快门开始，再按一次停止。若试到音量键，同一设备的音量加、减都能触发。':
 '无声播放可能暂停其他播放器。手表、耳机或键盘的「下一首」都能开启收音。「上一首」或暂停退出。';
 confirmAction('开启 40 分钟遥控待命？',modes[scenario]+' · '+input.name+'。待命时不开麦，随听在前台会持续亮屏。'+detail+'开始后音频会发送至百炼，请先取得录音同意。',()=>{
  $('remotePanel').close();
  if(!launchSession(true,useShutter))Phone.testRemote('off');
 },'开启待命');
});
bind('start',()=>{if(active)Phone.control(true);else launchSession(false)});
bind('trigger',()=>Phone.standby());
bind('recent',()=>{
 const rec=JSON.parse(Phone.sessions()).find(s=>s.id===current.id);
 if(rec) openRecord(rec);else toast('本次没有完整记录');
});
const bars=[];
for(let i=0;i<75;i++) {
 const bar=node('i','');$('bars').append(bar);bars.push(bar);
 bar.style.opacity=.29+.55*Math.pow(Math.sin(i*.24),2);
}
let lastLevel=-1;
function draw(level){
 if(!level && !lastLevel)return;
 lastLevel=level;
 bars.forEach((bar,i)=>{
  const x=Math.abs(i-37);
  const wave=level?.48+.52*Math.pow(Math.sin(Date.now()/480+i*.54),2):.73;
  let h=5+wave*(9+55*Math.pow((1+Math.cos(x*.36))*.5,2))*(.6+.5*Math.sin(i*19)**2);
  if(level)h*=.75+level/65;
  bar.style.height=(x<17?0:Math.min(124,h))+'px';
 });
}
function poll(){
 const s=JSON.parse(Phone.state());current=JSON.parse(s.snapshot);active=s.active;
 if($('remotePanel').open)trialResult(s);
 if(page==='settings'){
  for(const id of ['save','check','forget','ws','key','remember'])$(id).disabled=active||s.checking;
  set('probe',active?'听写期间无法修改配置':s.probe||'');return;
 }
 if(page!=='home')return;
 const live=active&&current.phase==='live', ending=active&&current.phase==='ending',armed=active&&current.phase==='armed';
 if(active && current.mode && scenario!==current.mode)mode(current.mode);
 const practice=scenario==='listening';
 for(const id of ['talkBtn','classBtn','listeningBtn','lang','interval'])$(id).disabled=active;
 $('hero').classList.toggle('active',active);$('hero').classList.toggle('armed',armed);
 $('start').disabled=ending||s.checking;$('armBtn').disabled=active||s.checking;
 const launch=practice?'开始听力':'开始听写';
 const action=armed?'取消待命':ending?'正在整理':active?'停止收音':launch;
 $('start').setAttribute('aria-label',action);
 set('status',active?current.status:(cfg.ready?'准备就绪':'待配置'));
 set('clock',armed?duration(current.standbyMs):active&&current.id?duration(Date.now()-current.id):'00:00');
 set('action',action);
 if(practice)set('waitHint',waitMs?'题目停顿约 '+(waitMs/1000)+' 秒后开始判断。也可以点「立即作答」。':'听完问题点「立即作答」。停止收音时会检查剩余题目。');
 set('desc',armed?'前台常亮 · 未收音 · '+current.deviceName:ending?(current.automaticEnd?'听力结束，正在整理最后的答案':'麦克风已关闭，正在接收末句'):s.checking?'正在检查云端连接':active&&!live?'等显示「正在听写」再说话':
  practice?(active?'第 '+(current.passage||1)+' 篇 · 参考答案同步到手表':waitMs?'听完问题，手表接收参考答案':'听完问题后点「立即作答」'):
  scenario==='class'?'每 '+seconds+' 秒整理新内容，提取课堂重点':quick?'短句直送手表，长句自动总结':'每段结束后，生成中文摘要');
 draw(live?current.level||0:0);
 show('ready',!active);show('armed',armed);show('running',active&&!armed);show('recent',!active&&current.count>0);
 show('viaMusic',!current.shutter);show('viaShutter',!!current.shutter);
 set('liveInput',(current.deviceName||'手机内置麦克风')+(current.remote&&!ending?(current.shutter?'　·　前台按快门停止':'　·　上一首停止'):''));
 const warning=current.error||current.hint||'';
 show('notice',!!warning);set('notice',warning);
 if(active){
  set('noteTitle',(kinds[current.kind]||(practice?'听力练习':'手表速记'))+(current.note&&current.count?' · '+current.count:''));
  set('note',current.note||(practice?'等待听力问题…':'等待第一段完整内容…'));
  set('timing',current.busy?(practice?'正在作答…':'正在总结…'):current.latency?(practice?'答题':'摘要')+'耗时 '+(current.latency/1000).toFixed(1)+' 秒':'');
  show('heardQuestion',practice&&!!current.question);set('heardQuestion',current.question||'');
  show('proof',practice&&!!current.evidence);set('evidence',current.evidence||'');
  set('questionStatus',(current.listeningStatus||'')+(current.trimmed?' · 材料较长，已使用最近部分':''));
  set('source',current.source||'正在等待原文…');
  set('target',current.target||'正在等待译文…');
  $('digest').disabled=ending||current.busy||!live;
  $('nextPassage').disabled=ending||!live;
 }
}
function list(){
 const box=$('sessions');box.replaceChildren();const records=JSON.parse(Phone.sessions());
 for(const r of records){
  const b=node('button','row record'),t=node('div','');
  t.append(node('strong','',(modes[r.mode]||'听写')+'　'+localTime(r.id,true)),
    node('p','',r.preview||'查看听写原文'));
  b.append(t,node('span','','›'));b.onclick=()=>openRecord(r);box.append(b);
 }
 if(!records.length)box.append(node('p','fine','还没有记录。结束听写后，来这里回看字幕和手表速记。'));
}
function openRecord(r){
 selected=r;lastPage=page;lines=JSON.parse(Phone.lines(String(r.id)));
 const practice=r.mode==='listening';
 set('title',modes[r.mode]||'听写');
 set('short',practice?'参考答案':'手表速记');
 set('exportBtn',practice?'导出参考答案':'导出速记');
 set('exportInfo',practice?'仅导出参考答案，不含题干、依据或双语全文。':'仅导出速记 JSON，可能包含短句译文和摘录。将文件放到电脑随听目录的 mcp/inbox 即可供接口读取。');
 set('meta',localTime(r.id,true)+'　'+(r.end?duration(r.end-r.id):'未结算')+'　译为'+(r.lang==='zh'?'中文':'英文'));
 go('detail');render(true);
}
function render(notes){
 short=notes;
 $('short').classList.toggle('chosen',short);$('full').classList.toggle('chosen',!short);
 const details=new Map();
 for(const l of lines)if(['question','evidence'].includes(l.kind))details.set(l.sourceId+l.kind,l.text);
 const snippets=lines.filter(l=>['quick','summary','excerpt','answer'].includes(l.kind)).map(l=>
  l.kind==='answer'?{...l,question:details.get(l.sourceId+'question'),evidence:details.get(l.sourceId+'evidence')}:l);
 entries=snippets;
 if(!short){
  const bySource=new Map();entries=[];
  for(const l of lines){
   if(!['source','translation'].includes(l.kind)) continue;
   if(!l.sourceId){entries.push({...l});continue}
   let pair=bySource.get(l.sourceId);
   if(!pair){pair={at:l.at,kind:'pair'};entries.push(pair);bySource.set(l.sourceId,pair)}
   pair[l.kind]=((pair[l.kind]||'')+' '+l.text).trim();
  }
 }
 $('lines').replaceChildren();shown=0;appendPage();
 if(!entries.length)$('lines').append(node('p','fine',short?'暂无手表速记，可查看双语全文。':'暂无完整字幕。'));
 for(const id of ['exportBtn','exportInfo'])show(id,short&&snippets.length>0&&!active);
 show('remove',!active);
}
function appendPage(){
 const end=Math.min(shown+60,entries.length);
 for(;shown<end;shown++){
  const l=entries[shown], b=node('article','block');
  b.append(node('div','stamp',localTime(l.at)+'　'+(kinds[l.kind]||'双语字幕')));
  if(l.kind==='pair'){
   if(l.source)b.append(node('p','cap',l.source));
   if(l.translation && l.translation!==l.source)b.append(node('div','translation',l.translation));
  }else {
   if(l.question)b.append(node('p','cue',l.question));
   b.append(node('div','entry',l.text));
   if(l.evidence){const proof=node('div','proof');proof.append(node('b','','原文依据'),node('p','',l.evidence));b.append(proof)}
  }
  $('lines').append(b);
 }
 show('more',shown<entries.length);
}
bind('short',()=>render(true));bind('full',()=>render(false));bind('more',appendPage);
bind('exportBtn',()=>Phone.exportNotes(String(selected.id)));
bind('remove',()=>confirmAction('删除这次记录？','本机的原文、译文和速记将一并删除，并清除随听的速记通知。已导出的文件仍会保留。',()=>{
 Phone.delete(String(selected.id));go('historyPage');
},'删除'));
refresh(false);seconds=cfg.seconds||20;quick=cfg.quick!==false;$('lang').value=cfg.lang||'zh';
waitMs=[0,1600,3600].includes(cfg.waitMs)?cfg.waitMs:1600;mode(cfg.mode||'talk');
poll();
document.addEventListener('visibilitychange',()=>{if(!document.hidden){refresh(false);poll()}});
function loop(){if(!document.hidden)poll();setTimeout(loop,active&&current.phase!=='armed'&&page==='home'?120:450)}
loop();
