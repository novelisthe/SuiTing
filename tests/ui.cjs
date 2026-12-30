const local=require('node:fs').existsSync(__dirname+'/tools.local.json')?require('./tools.local.json'):{};
const {chromium}=require(process.env.PW_CORE||local.playwrightCore||'playwright-core');
const {resolve}=require('path'),{pathToFileURL}=require('url'),assert=require('node:assert/strict');
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROME||'C:/Program Files/Google/Chrome/Application/chrome.exe',headless:true});
 try{
  const page=await browser.newPage({viewport:{width:393,height:852},hasTouch:true,isMobile:true});
  const errors=[];page.on('pageerror',e=>{errors.push(e.message);console.error(e)});
  await page.addInitScript(()=>{
   const cfg={ready:false,remember:false,ws:''};
   const id=Date.now()-36200;
   const history=[{mode:'class',lang:'zh',id,end:id+30000,preview:'周五上午九点在实验室集合，记得带测量记录。'}];
   const rows=[
    {kind:'translation',text:history[0].preview,at:id+1000,sourceId:'1'},
    {kind:'source',text:"We'll meet in the lab at nine on Friday morning. Bring the measurements.",at:id+1400,sourceId:'1'},
    {kind:'summary',text:history[0].preview,at:id+1900},
    {kind:'source',text:'<img src=x onerror=alert(1)>',at:id+2100,sourceId:'2'}
   ];
   window.s={snapshot:'{}',active:false,probe:''};window.calls=[];window.devicesForTest=[];
   window.Phone={
    settings:()=>JSON.stringify(cfg),state:()=>JSON.stringify(s),
    prefs:(mode,lang,seconds,quick,waitMs)=>Object.assign(cfg,{mode,lang,seconds,quick,waitMs}),
    workspaceInfo:raw=>JSON.stringify(raw.trim().includes('wrong-region')?{error:'请使用北京业务空间'}:{id:raw.trim().replace(/^https:\/\//,'').split('.')[0]}),
    save:(ws,key,remember)=>{window.receivedWorkspace=ws;Object.assign(cfg,{ws:JSON.parse(Phone.workspaceInfo(ws)).id,ready:true,remember});return ''},
    forget:()=>cfg.ready=false,notifyTest:()=>calls.push('notice'),probeCloud:()=>s.probe='模拟通过',
    inputs:()=>JSON.stringify({devices:devicesForTest}),
    standby:()=>{calls.push('trigger');s.snapshot=JSON.stringify({...JSON.parse(s.snapshot),phase:'live',status:'正在听写',id});},
    testRemote:type=>{s.trialReady=false;s.trialText=type==='off'?'':type==='music'?'手机已启动无声播放 · 等待下一首按键':'等候快门按键 · 60 秒内试按一次'},
    start:(mode,lang,sec,quick,waitMs,remote,device,deviceName,shutter)=>{
     if(remote) {
      calls.push([shutter?'shutter':'armed',mode,device]);s.active=true;
      s.snapshot=JSON.stringify({phase:'armed',status:'等待手表',standbyMs:2400000,remote:true,shutter,mode,deviceName});return;
     }
     calls.push([mode,lang,sec,quick,waitMs]);
     if(mode==='listening'){
      const question="When will the bus leave today?",evidence="Today it will leave at nine because of the rain.",note="B · At nine · 上午九点";
      s.active=true;s.snapshot=JSON.stringify({phase:'live',id,status:'正在听写',mode,passage:1,level:35,
       source:question,target:'今天公交车几点发车？',note,kind:'answer',question,evidence,count:1,latency:840,
       listeningStatus:'已找到原文依据，继续听下一题'});
      history.push({id,mode,lang,end:id+30000,preview:note});
      rows.splice(0,rows.length,...['answer','question','evidence'].map((kind,k)=>({kind,text:[note,question,evidence][k],at:id+9000,sourceId:'answer/1'})));
      return;
     }
     s.active=true;s.snapshot=JSON.stringify({phase:'live',id,status:'正在听写',mode,
      level:34,source:rows[1].text,target:rows[0].text,note:rows[2].text,kind:'summary',count:1,latency:680});
    },
    control:stop=>{calls.push(stop?'stop':'digest');if(stop)s.active=false},
    nextPassage:()=>{calls.push('next');s.snapshot=JSON.stringify({phase:'live',id,status:'正在听写',mode:'listening',passage:2,count:1})},
    sessions:()=>JSON.stringify(history),lines:()=>JSON.stringify(rows),
    exportNotes:()=>calls.push('export'),delete:()=>history.pop()
   };
  });
  await page.goto(pathToFileURL(resolve('web/index.html')).href);
  const click=id=>page.locator('#'+id).click({timeout:3000});
  const value=id=>page.locator('#'+id).textContent();
  const snap=path=>page.screenshot({path:'build/'+path+'.png',fullPage:true});
  await snap('home');
  await click('armBtn');assert.equal(await value('testKey'),'试按快门');
  await click('musicTab');await click('testKey');await page.evaluate(()=>poll());
  assert.match(await value('trialMessage'),/等待下一首/);
  await click('closeRemote');assert.deepEqual(await page.evaluate(()=>calls),[]);
  await click('test');await click('start');
  const address='https://ws-example12345678901234.cn-beijing.maas.aliyuncs.com/compatible-mode/v1';
  await page.focus('#ws');await page.keyboard.insertText(address);
  assert.equal(await page.inputValue('#ws'),address,'Pasting the full workspace endpoint must not truncate it');
  assert.match(await value('wsHelp'),/ws-example12345678901234/);
  await page.evaluate(()=>{document.activeElement.blur();window.scrollTo(0,0)});
  await snap('settings');
  await page.fill('#ws','wrong-region');await click('save');
  assert.equal(await page.evaluate(()=>window.receivedWorkspace),undefined);
  assert.match(await value('wsHelp'),/北京/);
  await page.fill('#ws',address);
  await page.fill('#key','placeholder');await click('remember');await click('save');
  assert.equal(await page.evaluate(()=>window.receivedWorkspace),address);
  assert.equal(await page.inputValue('#key'),'');
  await click('setupBtn');
  assert.equal(await page.inputValue('#ws'),'ws-example12345678901234');
  await page.fill('#ws',address);await click('check');
  assert.equal(await value('probe'),'模拟通过','Equivalent addresses should allow a connection check');
  await page.evaluate(()=>back());
  await click('chooseInput');
  assert.match(await value('inputHelp'),/未发现/);
  await page.evaluate(()=>window.devicesForTest=[{id:7,name:'REDMI Watch 6'}]);await click('reloadInputs');
  await page.locator('#devices button').nth(1).click();
  assert.equal(await value('deviceLabel'),'REDMI Watch 6');
  await page.evaluate(()=>window.devicesForTest=[]);
  await click('start');assert.match(await value('toast'),/原蓝牙设备不可用/);
  await click('chooseInput');await page.locator('#devices button').first().click();
  await page.evaluate(()=>document.getElementById('toast').hidden=true);
  await click('armBtn');await click('musicTab');await click('armNext');
  assert.match(await value('question'),/40 分钟/);await click('no');
  await click('testKey');await page.evaluate(()=>{s.trialReady=true;s.trialText='已收到「下一首」 · 未收音';poll()});
  assert.match(await value('trialMessage'),/下一首/);await snap('watch-test');
  await click('armNext');await click('yes');
  await page.waitForSelector('#armed:visible',{timeout:3000});
  assert.equal(await value('action'),'取消待命');
  assert.equal(await value('clock'),'40:00');assert.match(await value('desc'),/常亮/);
  assert.equal(await page.locator('#running').isVisible(),false);
  await snap('music-armed');
  await click('trigger');await page.waitForSelector('#running:visible',{timeout:3000});
  assert.match(await value('liveInput'),/上一首停止/);
  await click('start');await page.waitForSelector('#ready:visible',{timeout:3000});
  await page.evaluate(()=>readyAt=0);
  await click('armBtn');await click('testKey');
  assert.ok(await page.locator('#armNext').isDisabled());
  await page.evaluate(()=>{s.trialReady=true;s.trialText='已收到 1 次 · 音量加';poll()});
  assert.ok(await page.locator('#armNext').isEnabled());
  await page.evaluate(()=>{s.trialText='已收到 2 次 · 音量加 → 音量减（均可用）';poll()});
  assert.match(await value('trialMessage'),/音量加 → 音量减/);
  await snap('shutter-test');
  await click('armNext');assert.match(await value('explain'),/同一设备/);await click('yes');
  await page.waitForSelector('#viaShutter:visible',{timeout:3000});
  await snap('remote');
  assert.equal(await value('clock'),'40:00');assert.match(await value('desc'),/常亮/);
  assert.equal(await page.locator('#viaMusic').isVisible(),false);
  await click('start');await page.waitForSelector('#ready:visible',{timeout:3000});
  await page.evaluate(()=>readyAt=0);
  await click('classBtn');await page.selectOption('#interval','10');await click('start');
  await page.waitForSelector('#note:visible',{timeout:3000});
  assert.match(await value('note'),/周五上午/);
  await page.evaluate(()=>document.getElementById('toast').hidden=true);
  await snap('class-live');
  await click('digest');await click('start');await click('recent');await click('full');
  assert.equal(await page.locator('#lines img').count(),0);
  assert.equal(await page.locator('#lines article').count(),2);
  assert.match(await value('lines'),/measurements/);await click('short');await click('exportBtn');
  await click('remove');await click('no');await click('remove');await click('yes');
  assert.match(await value('sessions'),/还没有/);
  await page.evaluate(()=>back());await click('listeningBtn');
  assert.match(await value('practiceGuide'),/自动停麦/);
  assert.equal(await page.inputValue('#interval'),'1600');
  await page.selectOption('#interval','3600');
  await page.evaluate(()=>{readyAt=0;document.getElementById('toast').hidden=true});
  await snap('listening');
  await click('start');await page.waitForSelector('#evidence:visible',{timeout:3000});
  assert.match(await value('heardQuestion'),/bus leave/);
  assert.match(await value('note'),/B · At nine/);
  assert.match(await value('evidence'),/because of the rain/);
  await snap('listening-live');
  await page.evaluate(()=>{
   window.beforeEnd=s.snapshot;s.snapshot=JSON.stringify({...JSON.parse(s.snapshot),phase:'ending',status:'已停止收音',
    automaticEnd:true,hint:'已识别听力结束语，收音和翻译已停止'});poll();
  });
  assert.match(await value('notice'),/翻译已停止/);
  assert.match(await value('desc'),/最后的答案/);assert.ok(await page.locator('#start').isDisabled());
  await page.evaluate(()=>{s.snapshot=beforeEnd;poll()});
  await click('digest');await click('nextPassage');await click('yes');
  await page.waitForFunction(()=>document.getElementById('desc').textContent.includes('第 2 篇'));
  assert.equal(await page.locator('#proof').isVisible(),false);
  await click('start');await click('recent');
  assert.equal(await value('title'),'英语听力');
  assert.match(await value('lines'),/bus leave/);assert.match(await value('lines'),/because of the rain/);
  assert.equal(await page.locator('#lines article').count(),1);
  await page.evaluate(()=>back());await click('setupBtn');await click('check');
  assert.equal(await value('probe'),'模拟通过');await click('forget');await click('yes');
  await page.evaluate(()=>back());await click('talkBtn');
  for(const width of [320,360,393,432]){
   await page.setViewportSize({width,height:760});
   await click('armBtn');await click('shutterTab');
   assert.ok(await page.locator('#remotePanel').evaluate(el=>el.scrollWidth<=el.clientWidth+1));
   await page.evaluate(()=>back());
   await click('listeningBtn');
   assert.ok(await page.locator('#listeningBtn').evaluate(b=>b.clientWidth>=b.scrollWidth && b.scrollHeight<=b.clientHeight));
   assert.equal(await page.inputValue('#interval'),'3600');
   assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true);
   await click('guide');
   await page.fill('#ws',address);
   assert.equal(await page.inputValue('#ws'),address);
   assert.ok(await page.locator('#ws').evaluate(el=>el.scrollWidth<=el.clientWidth+1 && el.scrollHeight<=el.clientHeight+1));
   assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
   await page.evaluate(()=>back());
  }
  assert.deepEqual(await page.evaluate(()=>calls),['notice',['armed','talk',0],'trigger','stop',['shutter','talk',0],'stop',['class','zh',10,true,1600],'digest','stop','export',
   ['listening','zh',10,true,3600],'digest','next','stop']);
  await page.addInitScript(()=>{
   window.utterances=[];
   Object.defineProperty(window,'speechSynthesis',{value:{cancel(){},getVoices(){return []},
     speak(u){utterances.push(u.text);window.currentSpeech=u;}}});
   window.setTimeout=(fn,ms)=>{window.gap=ms;queueMicrotask(fn)};
  });
  await page.goto(pathToFileURL(resolve('tests/player.html')).href);
  await click('first');
  await page.evaluate(()=>currentSpeech.onend());assert.match(await page.evaluate(()=>utterances[1]),/Option B/);
  await page.evaluate(()=>currentSpeech.onend());assert.match(await value('state'),/播放结束/);
  await click('second');
  for(let i=0;i<3;i++)await page.evaluate(()=>currentSpeech.onend());
  assert.equal(await page.evaluate(()=>gap),8000);
  assert.match(await page.evaluate(()=>utterances[5]),/What time/);
  await click('stop');assert.equal(await value('state'),'已停止');
  await click('endZh');assert.equal(await page.evaluate(()=>currentSpeech.lang),'zh-CN');
  assert.equal(await page.evaluate(()=>currentSpeech.text),'听力考试到此结束。');
  await page.evaluate(()=>currentSpeech.onend());assert.match(await value('state'),/自动停麦/);
  await click('endEn');assert.equal(await page.evaluate(()=>currentSpeech.lang),'en-US');
  assert.match(await page.evaluate(()=>currentSpeech.text),/end of the listening test/);
  await page.evaluate(()=>currentSpeech.onend());
  assert.deepEqual(errors,[]);console.log('UI tests passed. Phone bridge and PC speech controls simulated, no network.');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
