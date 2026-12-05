"use strict";
const $ = id => document.getElementById(id);
const labels = {playback:"Playback",artwork:"Artwork",catalog:"Catalog",account:"Account",library:"Library",app:"App"};
const fmt = n => Number(n).toLocaleString();
const date = t => t == null ? "—" : new Date(t*1000).toLocaleString(undefined,{month:"short",day:"numeric",hour:"2-digit",minute:"2-digit",second:"2-digit"});
let live = true, page = 1, pages = 1, selected = null, controller = null, serial = 0, busy = false, searchTimer;
function el(tag, text, className) {
  const node = document.createElement(tag);
  if(text !== undefined) node.textContent = text;
  if(className) node.className = className;
  return node;
}
function svg(tag, attrs, text) {
  const node = document.createElementNS("http://www.w3.org/2000/svg",tag);
  for(const [key,value] of Object.entries(attrs)) node.setAttribute(key,String(value));
  if(text !== undefined) node.textContent = text;
  return node;
}
function drawChart(data) {
  const chart=$("chart"), w=680,h=214,left=42,right=16,top=13,bottom=32;
  const plotW=w-left-right, plotH=h-top-bottom;
  const max=Math.max(4,...data.trend.map(p=>p.count));
  const tick=Math.ceil(max/4), ceiling=tick*4;
  chart.replaceChildren();
  for(let i=0;i<=4;i++){
    const y=top+plotH-i*plotH/4;
    chart.append(svg("line",{x1:left,y1:y,x2:w-right,y2:y,class:"grid-line"}),
      svg("text",{x:left-9,y:y+4,"text-anchor":"end",class:"axis-label"},fmt(i*tick)));
  }
  const slot=plotW/data.trend.length;
  data.trend.forEach((p,i)=>{
    const bh=p.count/ceiling*plotH;
    const bar=svg("rect",{x:left+i*slot+3,y:top+plotH-bh,width:Math.max(1,slot-6),height:bh,rx:3,class:"bar"});
    bar.append(svg("title",{},date(p.time)+" · "+p.count+" reports"));
    chart.append(bar);
    if([0,6,12,18,23].includes(i)){
      const t=new Date(p.time*1000);
      const label=data.range==="1h"||data.range==="24h"?t.toLocaleTimeString(undefined,{hour:"2-digit",minute:"2-digit"}):t.toLocaleDateString(undefined,{month:"short",day:"numeric"});
      chart.append(svg("text",{x:left+i*slot+slot/2,y:h-7,"text-anchor":i===0?"start":i===23?"end":"middle",class:"axis-label"},label));
    }
  });
  $("chart-empty").hidden=data.total!==0;
}
function tag(component) {return el("span",labels[component]||component,"tag "+component);}
function showDetails(event){
  selected=event;
  $("detail-title").textContent=event.operation;
  const fields=$("detail-fields");fields.replaceChildren();
  for(const [label,value] of [["Received",date(event.received_at)],["Component",labels[event.component]],["Error type",event.error_type],["Code",event.code??"—"],["Android SDK",event.android_sdk],["App version",event.app_version],["Event ID",event.id]]){
    fields.append(el("dt",label),el("dd",String(value??"—")));
  }
  $("detail-frames").textContent=event.frames.length?event.frames.join("\n"):"No app stack frames available for this report.";
  $("copy-status").textContent="";
  $("details").showModal();
}
function render(data){
  $("total").textContent=fmt(data.total);
  $("playback").textContent=fmt(data.counts.playback);
  $("artwork").textContent=fmt(data.counts.artwork);
  $("crashes").textContent=fmt(data.crashes);
  $("range-label").textContent=$("range").selectedOptions[0].textContent;
  drawChart(data);
  const breakdown=$("breakdown");breakdown.replaceChildren();
  for(const [component,name] of Object.entries(labels)){
    const count=data.counts[component]||0;
    const row=el("button",undefined,"component-row");
    row.type="button";row.setAttribute("aria-label","Filter "+name+" reports: "+count);
    const progress=el("progress");progress.max=Math.max(1,data.total);progress.value=count;
    row.append(el("span",name),progress,el("strong",fmt(count)));
    row.addEventListener("click",()=>{$("component").value=component;page=1;load();$("reports").scrollIntoView({behavior:"smooth"});});
    breakdown.append(row);
  }
  const top=$("top-issues");top.replaceChildren();
  for(const issue of data.top){
    const row=el("div",undefined,"issue");
    const badge=el("div");badge.append(tag(issue.component));
    row.append(badge,el("span",issue.operation,"issue-name"),el("strong",fmt(issue.count)));top.append(row);
  }
  if(!data.top.length)top.append(el("div","No recurring issues recorded yet.","no-issues"));
  const rows=$("rows");rows.replaceChildren();
  for(const event of data.events){
    const tr=el("tr"), comp=el("td"), details=el("td"), button=el("button","Inspect","details-btn");
    comp.append(tag(event.component));
    button.type="button";button.addEventListener("click",()=>showDetails(event));details.append(button);
    tr.append(el("td",date(event.received_at)),comp,el("td",event.operation),el("td",event.error_type),el("td",String(event.code??"—")),details);
    rows.append(tr);
  }
  $("empty").hidden=data.events.length>0;
  $("result-count").textContent=fmt(data.filtered_total)+" matching reports · latest first";
  page=data.page;pages=Math.max(1,Math.ceil(data.filtered_total/data.page_size));
  $("page-label").textContent="Page "+page+" of "+pages;
  $("prev").disabled=page<=1;$("next").disabled=page>=pages;
  $("updated").textContent="Updated "+new Date().toLocaleTimeString();
}
async function load(){
  if(controller)controller.abort();
  controller=new AbortController();
  const current=++serial;
  busy=true;
  try{
    const params=new URLSearchParams({range:$("range").value,component:$("component").value,q:$("query").value,page:String(page)});
    const response=await fetch("/v1/dashboard?"+params,{cache:"no-store",signal:controller.signal});
    if(!response.ok)throw Error("Request failed");
    const data=await response.json();
    if(current!==serial)return;
    render(data);
    $("connection").textContent=live?"Live · 5s refresh":"Connected · paused";
    $("connection").className="connection online";
    $("notice").hidden=true;
  }catch(error){
    if(error.name==="AbortError"||current!==serial)return;
    $("connection").textContent="Disconnected";
    $("connection").className="connection offline";
    $("notice").textContent="Unable to refresh. Check that the Python server and private Codespaces port are running. Previously loaded data may be stale.";
    $("notice").hidden=false;
  }finally{if(current===serial)busy=false;}
}
for(const id of ["range","component"]){$(id).addEventListener("change",()=>{page=1;load();});}
$("query").addEventListener("input",()=>{clearTimeout(searchTimer);searchTimer=setTimeout(()=>{page=1;load();},250);});
$("clear").addEventListener("click",()=>{$("component").value="all";$("query").value="";page=1;load();});
$("refresh").addEventListener("click",load);
$("prev").addEventListener("click",()=>{if(page>1){page--;load();}});
$("next").addEventListener("click",()=>{if(page<pages){page++;load();}});
$("live-toggle").addEventListener("click",()=>{
  live=!live;$("live-toggle").setAttribute("aria-pressed",String(live));
  $("live-toggle").textContent=live?"Pause live updates":"Resume live updates";
  if(live)load();else if($("connection").classList.contains("online"))$("connection").textContent="Connected · paused";
});
$("close-detail").addEventListener("click",()=>$("details").close());
$("copy").addEventListener("click",async()=>{
  if(!selected)return;
  try{await navigator.clipboard.writeText(JSON.stringify(selected,null,2));$("copy-status").textContent="Copied.";}
  catch{$("copy-status").textContent="Clipboard unavailable in this browser.";}
});
document.querySelectorAll(".nav-item").forEach(item=>item.addEventListener("click",()=>{
  document.querySelectorAll(".nav-item").forEach(link=>link.classList.remove("active"));item.classList.add("active");
}));
load();setInterval(()=>{if(live&&!busy)load();},5000);
