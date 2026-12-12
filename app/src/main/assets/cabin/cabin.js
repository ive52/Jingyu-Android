'use strict';
const main=document.querySelector('main'), title=document.querySelector('#title'), sky=document.querySelector('#sky');
let tab=Cabin.startTab(),state,wallRev=0;
const pages={home:'陪伴手帐',letters:'小鲸鱼来信',theme:'聊天外观',visits:'陪伴偏好',thoughts:'小鲸鱼的碎碎念',posts:'私人动态',journal:'潮汐日记',memories:'记忆便笺',memoryMap:'记忆星图',life:'生命面板',ledger:'用量与记账',checks:'鲸鱼足迹',wishes:'一起完成',game:'灯塔来信',card:'今日抽牌'};
const el=(tag,text,c)=>{const n=document.createElement(tag);if(text!==undefined)n.textContent=text;if(c)n.className=c;return n};
function btn(label,fn,c){const b=el('button',label,c);b.onclick=fn;return b}
function box(parent=main,c='box'){const b=el('div',undefined,c);parent.append(b);return b}
function note(parent,text){parent.append(el('p',text,'note'))}
function section(name,items){main.append(el('h2',name));const g=box(main,'group');for(const [id,desc] of items){const b=btn('',()=>go(id)),s=el('span');s.append(el('b',pages[id]),el('span',desc,'hint'));b.append(s,el('span','›','arrow'));g.append(b)}}
function dateStamp(){const d=new Date();return d.getFullYear()+'-'+String(d.getMonth()+1).padStart(2,'0')+'-'+String(d.getDate()).padStart(2,'0')}
function checkDays(){return [...new Set(state.checks.map(row=>row.text))].sort().reverse()}
function dated(row){return new Date(row.at).toLocaleString('zh-CN',{month:'short',day:'numeric',hour:'2-digit',minute:'2-digit'})}
function go(id){tab=id;draw();window.scrollTo(0,0)}
function back(){if(tab==='home')return false;go('home');return true}
window.back=back;document.querySelector('#back').onclick=()=>{if(!back())Cabin.close()};
function refreshWall(){wallRev++;draw()}window.refreshWall=refreshWall;
function setting(k,v){Cabin.setting(k,String(v));draw()}
function entry(k,v){Cabin.entry(k,v);draw()}
function entries(k,remove=true){const a=state[k],b=box();if(!a.length){note(b,'还没有记录。');return}for(let i=a.length-1;i>=0;i--){const r=a[i],line=el('div',undefined,'entry');line.append(el('span',dated(r),'meta'),el('p',r.text));if(remove)line.append(btn(k==='wishes'?'标记完成':'移除',()=>{Cabin.remove(k,i);draw()}));b.append(line)}}
function writer(k,label,hint){const b=box(),t=el('textarea');t.setAttribute('aria-label',hint);t.placeholder=hint;b.append(t,btn(label,()=>{if(t.value.trim())entry(k,t.value)},'primary'));entries(k)}
function sw(g,k,label,desc){const b=btn('',()=>setting(k,!state[k])),wrap=el('span');wrap.append(el('b',label),el('span',desc,'hint'));b.setAttribute('role','switch');b.setAttribute('aria-checked',String(state[k]));b.append(wrap,el('span','',state[k]?'switch on':'switch'));g.append(b)}
function memoryStar(list, label, text, date=''){
    const item=el('details',undefined,'memory-star');
    const toggle=el('summary');
    toggle.append(el('span',label,'star-title'));
    if(date)toggle.append(el('span',date,'meta'));
    item.append(toggle,el('p',text,'star-text'));
    list.append(item);
}
function drawMemoryMap(){
    const memories=state.memories.filter(row=>typeof row.text==='string'&&row.text.trim());
    const summary=Cabin.localSummary();
    if(!memories.length&&!summary){
        const empty=box();
        note(empty,'还没有记忆。把想留住的称呼、约定或偏好写成便笺。');
        empty.append(btn('添加记忆',()=>go('memories'),'primary'));
        return;
    }
    const list=box(main,'box memory-stars');
    for(const row of memories.slice().reverse()){
        const label=row.text.trim().split(/\n/,1)[0];
        memoryStar(list,label,row.text,Number.isFinite(row.at)&&row.at>0?dated(row):'');
    }
    if(summary)memoryStar(list,'聊天交接摘要',summary);
    main.append(btn('打开记忆便笺',()=>go('memories')));
}
function drawLife(){
    const days=checkDays();
    const heading=box(main,'feature life-days');
    const count=el('p');
    count.append(el('strong',days.length),el('span',' 天打卡'));
    heading.append(count);
    if(days.length)heading.append(el('span','最近打卡 '+days[0],'meta'));
    heading.append(btn(days[0]===dateStamp()?'查看足迹':'去打卡',()=>go('checks')));
    const list=box(main,'group life-records');
    for(const [id,source,label] of [
        ['letters','letters','小鲸鱼来信'],['journal','journal','潮汐日记'],
        ['posts','posts','私人动态'],['thoughts','thoughts','小鲸鱼的碎碎念'],
        ['memories','memories','记忆便笺']
    ]){
        const open=btn('',()=>go(id));
        open.append(el('span',label),el('b',String(state[source].length)));
        list.append(open);
    }
}
const story={pier:['潮水退了。脚下的木栈道露出一封封着蓝蜡的信。','沿栈道去灯塔','lamp','循信上的地图去礁石','rock'],lamp:['守灯人递来一把生锈的钥匙。楼上传出短短三声敲击。','把灯点亮','light','敲三下回应','reply'],rock:['礁石缝里藏着一只小铜铃，另一端系着浮标。','摇响铜铃','reply','游向浮标','boat'],light:['光束扫过海面，一艘迷航的小船找到了港口。你把信交到了收信人手上。'],reply:['回声从海里浮起来。一群白鲸围成一圈，带回了失落多年的航海日记。'],boat:['你解下浮标里的漂流瓶，把旧信和新的坐标一起带回了岸上。']};
const cards=[['灯塔','留意今天能为你指路的一件小事。'],['海螺','给一位想念的人留一句话。'],['晚潮','腾出十分钟，收好一件挂心的事。'],['帆影','今天可以试一件很小的新事。'],['海萤','记下一个差点被忽略的好瞬间。'],['锚','给自己安排一段安静时间。']];
function draw(){
state=JSON.parse(Cabin.state());document.documentElement.classList.toggle('dark',state.dark);
const lightAccent=state.accent;document.documentElement.style.setProperty('--tint',lightAccent);
document.documentElement.style.setProperty('--blur',(state.blur*2)+'px');sky.style.backgroundImage=state.wall?'linear-gradient(#71889533,#617b9122),url(/wall?v='+wallRev+')':'';
title.textContent=pages[tab];main.replaceChildren();let b,g,row;
switch(tab){
case 'home':
 b=box(main,'feature');b.append(el('small',new Date().toLocaleDateString('zh-CN',{month:'long',day:'numeric',weekday:'long'})),el('p','和小鲸鱼相伴打卡 '+checkDays().length+' 天'));b.append(btn(checkDays().includes(dateStamp())?'查看今天的足迹':'去打卡',()=>go('checks')));
 section('陪伴',[...[['letters','小鲸鱼单独写给你的信']],...[['memoryMap','点开星点，回看留在这个身份的记忆'],['life','查看打卡、来信和陪伴记录'],['thoughts','小鲸鱼在聊天后留下的想法']],['posts','发布和回看本机动态'],['journal','记下今天值得留住的一刻'],['memories','收藏希望小鲸鱼记得的事']]);
 section('一起玩',[['game','选择下一步，故事会沿着不同航线发展'],['card','抽一张海洋主题的今日灵感牌'],['wishes','把想一起做的事情记下来']]);
 section('设置与记录',[['theme','主题色、壁纸和模糊程度'],['visits','主动联系、免打扰与记忆偏好'],['ledger','服务返回的 Token 和手动账目'],['checks','签到天数和成长记录']]);break;
case 'theme':
 b=box();b.append(el('b','主题色'));row=box(b,'buttons');for(const [name,color] of [['海湾','#08718a'],['松针','#336955'],['紫藤','#705591'],['珊瑚','#a35155'],['暮蓝','#455e9e']]){const s=btn('',()=>setting('tint',color),'swatch');s.style.background=color;s.setAttribute('aria-label',name);s.setAttribute('aria-pressed',state.accent===color);row.append(s)}
 b=box();b.append(el('b','聊天壁纸'));row=box(b,'buttons');row.append(btn('从相册选择',()=>Cabin.photo()),btn('恢复鲸语壁纸',()=>{Cabin.clearPhoto();refreshWall()}));const slider=el('input');slider.type='range';slider.min=0;slider.max=5;slider.value=state.blur;slider.setAttribute('aria-label','壁纸模糊');slider.oninput=()=>document.documentElement.style.setProperty('--blur',(slider.value*2)+'px');slider.onchange=()=>setting('blur',slider.value);b.append(el('h2','壁纸模糊'),slider);break;
case 'journal':writer(tab,'记下今天','今天发生了什么？');break;
case 'memories':writer(tab,'保存记忆','写下称呼、约定或偏好');break;
case 'memoryMap':drawMemoryMap();break;
case 'life':drawLife();break;
case 'wishes':writer(tab,'加入清单','想一起做什么？');break;
case 'posts':writer(tab,'发布动态','分享此刻');break;
case 'letters':Cabin.readLetters();entries('letters',false);break;
case 'thoughts': b=box();note(b,'开启碎碎念后，小鲸鱼会在聊完一轮时另写一句。使用当前身份的模型额度。');b.append(btn('陪伴偏好',()=>go('visits')));entries(tab);break;
case 'visits':
 g=box(main,'group');
 {sw(g,'voiceCards','语音回复','约三分之二的短回复可点播，也能展开原文');sw(g,'replyStickers','随语境发表情','轻松对话里按内容配一张表情');sw(g,'initiative','主动来信','有近期聊天时，偶尔在此留一封信');sw(g,'post','主动动态','有聊天素材时写入私人动态');sw(g,'thought','AI 碎碎念','回复后额外调用一次模型');sw(g,'time','时间感知','告诉模型当前时间和距离上一轮的间隔');sw(g,'autoMemory','AI 自动记忆','聊天后提取明确说过的偏好和约定，会使用当前 API');sw(g,'recall','带上记忆','聊天时带上已保存的记忆便笺');sw(g,'summarize','对话摘要','后台整理上下文，聊天记录始终保留；关闭后使用原文摘录续接');
 b=box();note(b,'主动内容使用本机身份的 API，每天至多一次。系统可能推迟后台任务。');row=box(b,'hours');for(const [k,t] of [['quietStart','免打扰开始'],['quietEnd','结束']]){const l=el('label',t),n=el('input');n.type='number';n.min=0;n.max=23;n.value=state[k];n.onchange=()=>{if(n.checkValidity()&&n.value!=='')setting(k,n.value)};l.append(n);row.append(l)}}break;
case 'ledger':
 g=box(main,'meter');for(const [name,num] of [['API 调用',state.requests],['已回报 Token',state.tokens]]){b=box(g);b.append(el('small',name),el('strong',num.toLocaleString()))}
 b=box();note(b,'已获得用量的调用 '+state.metered+' 次。金额以服务商账单为准，可在下方自行记账。');writer('expenses','记一笔','例如：模型账户充值 10 元');break;
case 'checks':
 b=box(main,'feature');const today=dateStamp(),days=checkDays(),done=days.includes(today);const fish=el('img',undefined,'pet');fish.src='/avatar';fish.alt='小鲸鱼';b.append(fish,el('small','累计相伴'),el('p',days.length+' 天'));const ck=btn(done?'今天已打卡':'今天打卡',()=>entry('checks',today),'primary');ck.disabled=done;b.append(ck);b=box();for(const day of days)b.append(el('span',day,'day'));break;
case 'game':{const id=story[state.game]?state.game:'pier',s=story[id];b=box(main,'feature');b.append(el('small','文字冒险 · 灯塔来信'),el('p',s[0]));row=box(b,'buttons');for(let i=1;i<s.length;i+=2)row.append(btn(s[i],()=>setting('game',s[i+1])));if(s.length===1)row.append(btn('从码头重新出发',()=>setting('game','pier'),'primary'));break}
case 'card':{b=box(main,'feature');const idx=Number(state.card),c=state.card!==''&&cards[idx];b.append(el('small','今日灵感'));if(c)b.append(el('p',c[0]),el('p',c[1]));b.append(btn(c?'再抽一张':'抽一张牌',()=>setting('card',Math.floor(Math.random()*cards.length)),'primary'));break}
}}
draw();