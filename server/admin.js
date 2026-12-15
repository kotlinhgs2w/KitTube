// The admin page: one HTML file, talking to /admin/api/* with the admin key.
import { ICONS } from "./icons.js";

export const PAGE = `<!doctype html>
<html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex">
<title>KitsuTube · админ-панель</title>
<style>
:root{color-scheme:dark;--bg:#14161a;--card:#1d2026;--line:#2c313a;--ink:#eef1f6;--dim:#9aa3b2;--acc:#8e44f0}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.4 system-ui,sans-serif}
main{max-width:720px;margin:0 auto;padding:20px 16px 60px}h1{font-size:22px;margin:8px 0 4px}p.sub{color:var(--dim);margin:0 0 20px}
.card{background:var(--card);border:1px solid var(--line);border-radius:18px;padding:16px;margin-bottom:16px}
label{display:block;color:var(--dim);font-size:13px;margin:0 0 6px}
input,select,button{font:inherit;border-radius:12px;border:1px solid var(--line);background:#12141a;color:var(--ink);padding:12px 14px}
input,select{width:100%}button{cursor:pointer;background:var(--acc);border-color:transparent;font-weight:600}
button.quiet{background:transparent;border-color:var(--line);color:var(--dim);padding:8px 12px;font-weight:500}
.row{display:flex;gap:10px;align-items:end;flex-wrap:wrap}.row>div{flex:1 1 180px}.row>button{flex:0 0 auto}
.kinds{display:flex;gap:8px;margin:0 0 14px;flex-wrap:wrap}
.kind{flex:1 1 150px;display:flex;gap:10px;align-items:center;border:2px solid var(--line);border-radius:14px;padding:8px 10px;cursor:pointer}
.kind.on{border-color:var(--acc);background:#262033}.kind img{width:40px;height:40px}.kind b{display:block}.kind span{color:var(--dim);font-size:12px}
.item{display:flex;align-items:center;gap:12px;padding:10px 0;border-top:1px solid var(--line)}.item:first-child{border-top:0}
.item img{width:34px;height:34px}.item .who{flex:1;min-width:0}.item .who b{display:block;overflow:hidden;text-overflow:ellipsis}
.item .who span{color:var(--dim);font-size:13px}#msg{min-height:22px;margin:8px 0 0;color:var(--dim)}#msg.bad{color:#ff7a7a}#msg.good{color:#7be09a}
.hide{display:none}
</style></head><body><main>
<h1>KitsuTube · значки</h1><p class="sub">Выдача значков по имени канала (@юзернейму).</p>

<div class="card" id="login">
  <label for="key">Ключ администратора</label>
  <div class="row"><div><input id="key" type="password" autocomplete="current-password" placeholder="ключ"></div>
  <button id="enter">Войти</button></div>
  <div id="msg"></div>
</div>

<div class="hide" id="panel">
  <div class="card">
    <label for="who">Юзернейм или ссылка на канал</label>
    <input id="who" placeholder="@NURBEK555-o5t или https://www.youtube.com/@NURBEK555-o5t" autocapitalize="off" autocomplete="off">
    <div style="height:14px"></div>
    <div class="kinds" id="kinds"></div>
    <button id="give">Выдать значок</button>
    <div id="msg2"></div>
  </div>
  <div class="card"><div id="list"></div></div>
  <button class="quiet" id="out">Выйти</button>
</div>
</main>
<script>
const ICONS=${JSON.stringify(ICONS)};
const KINDS=[["creator","Создатель","корона над иконкой"],["friend","Друг создателя","красная иконка"],["supporter","Саппортер","фиолетовая иконка"]];
const $=(id)=>document.getElementById(id);
let key=sessionStorage.getItem("key")||"",kind="friend";
function say(el,text,cls){el.textContent=text;el.className=cls||"";}
async function api(path,body){
  const r=await fetch("/admin/api/"+path,{method:"POST",headers:{"x-admin":key,"content-type":"application/json"},body:JSON.stringify(body||{})});
  const j=await r.json().catch(()=>({}));if(!r.ok)throw new Error(j.error||("ошибка "+r.status));return j;}
function kinds(){$("kinds").innerHTML="";for(const [k,n,d] of KINDS){const el=document.createElement("div");
  el.className="kind"+(k===kind?" on":"");el.innerHTML='<img src="'+ICONS[k]+'"><div><b>'+n+'</b><span>'+d+'</span></div>';
  el.onclick=()=>{kind=k;kinds();};$("kinds").appendChild(el);}}
async function refresh(){
  const j=await api("list");$("list").innerHTML="";
  if(!j.badges.length){$("list").textContent="Пока никому не выдано.";return;}
  for(const b of j.badges){const el=document.createElement("div");el.className="item";
    const n=KINDS.find((x)=>x[0]===b.kind);
    el.innerHTML='<img src="'+ICONS[b.kind]+'"><div class="who"><b></b><span></span></div><button class="quiet">Забрать</button>';
    el.querySelector("b").textContent="@"+b.handle;
    el.querySelector("span").textContent=(n?n[1]:b.kind)+(b.name?" · "+b.name:"");
    el.querySelector("button").onclick=async()=>{if(!confirm("Забрать значок у @"+b.handle+"?"))return;
      try{await api("revoke",{handle:b.handle});await refresh();}catch(e){say($("msg2"),e.message,"bad");}};
    $("list").appendChild(el);}}
async function open(){
  try{await refresh();$("login").classList.add("hide");$("panel").classList.remove("hide");kinds();}
  catch(e){sessionStorage.removeItem("key");$("login").classList.remove("hide");$("panel").classList.add("hide");say($("msg"),e.message,"bad");}}
$("enter").onclick=()=>{key=$("key").value.trim();sessionStorage.setItem("key",key);open();};
$("key").onkeydown=(e)=>{if(e.key==="Enter")$("enter").click();};
$("give").onclick=async()=>{say($("msg2"),"…");
  try{const j=await api("grant",{handle:$("who").value,kind});say($("msg2"),"Выдано: @"+j.handle,"good");$("who").value="";await refresh();}
  catch(e){say($("msg2"),e.message,"bad");}};
$("out").onclick=()=>{sessionStorage.removeItem("key");location.reload();};
if(key)open();
</script></body></html>`;
