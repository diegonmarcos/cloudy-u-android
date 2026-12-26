#!/bin/bash
# No local Gradle. Words are read with shell rules (as main-only-push): only a word in command position counts, a heredoc
# body counts only when it feeds sh/bash, and a script run by `sh|bash|source|.` FILE or ./FILE is read and checked too.
# Residual gap: indirect runners are not followed (make, npm run, other interpreters, eval, ssh strings, and a script
# created by echo/printf/cp and run in the same command).
. "$(dirname "$0")/_lib.sh"
why="$(CMD="$CMD" node -e '
const fs=require("fs"),path=require("path");
const SH=/(^|\/)(sh|bash|zsh|dash)$/,GR=/(^|\/)gradlew?$/;
// prefix words that leave the next word in command position -> their options that take a value
const PRE={sudo:/^-[ugCDhprtU]$/,env:/^-[uCS]$/,xargs:/^-[IndPLnsEa]$/,timeout:/^-[sk]$/,flock:/^-[wE]$/,nice:/^-n$/,exec:/^-a$/,time:/^-[fo]$/,
  nohup:0,setsid:0,stdbuf:0,command:0,then:0,do:0,else:0,if:0,elif:0,while:0,until:0,"!":0,"{":0};
function segs(s){ // [words] per simple command; .to is its stdout file, .doc its heredoc body
  const out=[];let w=[],cur=null,i=0,docs=[],redir="",line=0;
  const word=()=>{if(cur!==null){if(!redir)w.push(cur);else if(redir.includes(">"))w.to=cur;redir="";cur=null}};
  const end=()=>{word();redir="";if(w.length)out.push(w);w=[]};
  while(i<s.length){const c=s[i];
    if(c==="\x27"){const j=s.indexOf("\x27",i+1),e=j<0?s.length:j;cur=(cur||"")+s.slice(i+1,e);i=e+1;continue}
    if(c==="\""){let q="";for(i++;i<s.length&&s[i]!=="\"";i++){if(s[i]==="\\"&&i+1<s.length)i++;q+=s[i]}i++;cur=(cur||"")+q;
      for(const m of q.matchAll(/\$\(([^()]*)\)|`([^`]*)`/g))out.push(...segs(m[1]||m[2]||""));continue}
    if(c==="\\"){if(s[i+1]!=="\n")cur=(cur||"")+(s[i+1]||"");i+=2;continue}
    if(c==="#"&&cur===null){while(i<s.length&&s[i]!=="\n")i++;continue}
    const h=c==="<"&&s[i+1]==="<"&&s[i+2]!=="<"&&/^<<-?[ \t]*\\?(["\x27]?)([A-Za-z_][\w.-]*)\1/.exec(s.slice(i));
    if(h){word();docs.push({tag:h[2],seg:w});i+=h[0].length;continue}
    if(c===">"||c==="<"||(c==="&"&&s[i+1]===">")){if(/^\d+$/.test(cur||""))cur=null;word();redir=/^&?[<>]+[&|]?/.exec(s.slice(i))[0];i+=redir.length;continue}
    if(c==="\n"){end();i++;const here=out.slice(line);
      for(const d of docs){const m=new RegExp("^[ \\t]*"+d.tag.replace(/\./g,"\\.")+"[ \\t]*$","m").exec(s.slice(i));const n=m?m.index:s.length-i,body=s.slice(i,i+n);
        d.seg.doc=body;
        // fed to a shell: named on the heredoc command, or reading stdin further down its pipeline
        if(d.seg.some(x=>SH.test(x))||here.slice(here.indexOf(d.seg)+1).some(x=>SH.test(x[0])&&x.slice(1).every(a=>a[0]==="-")))out.push(...segs(body));
        i+=n+(m?m[0].length:0)}
      docs=[];line=out.length;continue}
    if(";&|()`".includes(c)){end();i++;continue}
    if(c===" "||c==="\t"){word();i++;continue}
    cur=(cur||"")+c;i++}
  end();return out}
const written={};
function script(f,cwd,depth){ // does the file run gradle
  const p=path.resolve(cwd,f.replace(/^(~|\$\{?HOME\}?)(?=\/)/,process.env.HOME));
  let t=written[p];
  if(t===undefined)try{const st=fs.statSync(p);if(!st.isFile()||st.size>1e6)return false;t=fs.readFileSync(p,"utf8")}catch(e){return false}
  if(t.includes("\0")||(/^#!/.test(t)&&!/^#!.*\b(sh|bash|zsh|dash)\b/.test(t)))return false;
  return check(t,cwd,depth+1)}
function check(s,cwd,depth){
  if(depth>4)return false;
  for(const w of segs(s)){
    let i=0,pre="";
    for(;i<w.length;i++){const x=w[i],b=x.split("/").pop();
      if(/^[A-Za-z_]\w*\+?=/.test(x))continue;
      if(Object.hasOwn(PRE,b)){pre=b;continue}
      if(pre&&x[0]==="-"){
        if(pre==="command"&&/[vV]/.test(x)){i=w.length;break}
        if(pre==="flock"&&x==="-c"&&check(w[i+1]||"",cwd,depth+1))return true;
        if(PRE[pre]&&PRE[pre].test(x))i++;continue}
      if(pre==="timeout"&&/^[\d.]+[smhd]?$/.test(x))continue;
      if(pre==="flock"){pre="";continue} // the lock file
      break}
    const c=w[i]||"";let file=null;
    if(GR.test(c))return true;
    if(c==="cd"){if(w[i+1])cwd=path.resolve(cwd,w[i+1].replace(/^~(?=\/|$)/,process.env.HOME))}
    else if(c==="source"||c===".")file=w[i+1];
    else if(SH.test(c)){
      let k=i+1,inline=false;
      for(;k<w.length&&/^[-+]./.test(w[k]);k++){if(/^-[a-z]*c[a-z]*$/.test(w[k]))inline=true;if(/^[-+][a-z]*o$/.test(w[k]))k++}
      if(inline){if(check(w[k]||"",cwd,depth+1))return true}
      else{if(GR.test(w[k]||""))return true;file=w[k]}}
    else if(c.includes("/"))file=c;
    if(file&&script(file,cwd,depth))return true;
    if(w.doc!==undefined){const to=w.to||(c==="tee"&&w.slice(i+1).find(a=>a[0]!=="-"));if(to)written[path.resolve(cwd,to)]=w.doc}
  }
  return false}
if(check(process.env.CMD,process.cwd(),0))process.stdout.write("1")')"
[ -z "$why" ] || block no-local-gradle 'no local Gradle runs: Android builds happen in CI only (trigger the workflow with devops_workflows_gha_trigger or gh workflow run).'
exit 0
