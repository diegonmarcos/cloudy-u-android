#!/bin/bash
# Only main is pushed. Words are read with shell rules (#2386): quotes are not part of a refspec, redirects and
# commit messages are not commands; the argument of `sh -c` / `bash -c` / `flock -c` and a heredoc fed to a shell are.
. "$(dirname "$0")/_lib.sh"
case "$CMD" in *git*) ;; *) exit 0 ;; esac
why="$(CMD="$CMD" node -e '
const SH=/(^|\/)(sh|bash|zsh|dash)$/;
function segs(s){ // [words] per simple command; a heredoc body is kept on its segment
  const out=[];let w=[],cur=null,i=0,docs=[],redir=false;
  const word=()=>{if(cur!==null){if(!redir)w.push(cur);redir=false;cur=null}};
  const end=()=>{word();redir=false;if(w.length)out.push(w);w=[]};
  while(i<s.length){const c=s[i];
    if(c==="\x27"){const j=s.indexOf("\x27",i+1),e=j<0?s.length:j;cur=(cur||"")+s.slice(i+1,e);i=e+1;continue}
    if(c==="\""){let q="";for(i++;i<s.length&&s[i]!=="\"";i++){if(s[i]==="\\"&&i+1<s.length)i++;q+=s[i]}i++;cur=(cur||"")+q;
      for(const m of q.matchAll(/\$\(([^()]*)\)|`([^`]*)`/g))out.push(...segs(m[1]||m[2]||""));continue}
    if(c==="\\"){if(s[i+1]!=="\n")cur=(cur||"")+(s[i+1]||"");i+=2;continue}
    if(c==="#"&&cur===null){while(i<s.length&&s[i]!=="\n")i++;continue}
    const h=c==="<"&&s[i+1]==="<"&&s[i+2]!=="<"&&/^<<-?[ \t]*(["\x27]?)([A-Za-z0-9_]+)\1/.exec(s.slice(i));
    if(h){word();docs.push({tag:h[2],seg:w});i+=h[0].length;continue}
    if(c===">"||c==="<"||(c==="&"&&s[i+1]===">")){if(/^\d+$/.test(cur||""))cur=null;word();i+=/^&?[<>]+[&|]?/.exec(s.slice(i))[0].length;redir=true;continue}
    if(c==="\n"){end();i++;
      for(const d of docs){const m=new RegExp("^[ \\t]*"+d.tag+"[ \\t]*$","m").exec(s.slice(i));const n=m?m.index:s.length-i;
        if(d.seg.some(x=>SH.test(x)))out.push(...segs(s.slice(i,i+n)));i+=n+(m?m[0].length:0)}
      docs=[];continue}
    if(";&|()`".includes(c)){end();i++;continue}
    if(c===" "||c==="\t"){word();i++;continue}
    cur=(cur||"")+c;i++}
  end();return out}
function check(s){
  for(const w of segs(s)){
    const sh=w.findIndex(x=>SH.test(x)||/(^|\/)flock$/.test(x));
    if(sh>=0)for(let k=sh+1;k<w.length-1;k++)if(/^-[a-z]*c$/.test(w[k])){const r=check(w[k+1]);if(r)return r}
    let i=0;
    for(;i<w.length;i++){const x=w[i];
      if(/^[A-Za-z_]\w*=/.test(x)||/^(sudo|env|nohup|nice|time|command|exec|then|do|else|if|elif|while|until|!|\{|xargs|setsid|stdbuf)$/.test(x)||x[0]==="-"||/^\d+[smhd]?$/.test(x))continue;
      if(x==="timeout")continue;
      if(x==="flock"){while(w[i+1]&&w[i+1][0]==="-"){i+=/^-[wE]$/.test(w[i+1])?2:1}i++;continue}
      break}
    if(!/(^|\/)git$/.test(w[i]||""))continue;
    for(i++;i<w.length&&w[i][0]==="-";i++)if(/^(-C|-c|--git-dir|--work-tree|--namespace)$/.test(w[i]))i++;
    if(w[i]!=="push")continue;
    const a=w.slice(i+1);
    if(a.includes("--delete")||a.includes("-d"))continue;
    if(a.some(x=>/^--(all|mirror|tags)$/.test(x)))return "push to main only (no --all/--mirror/--tags).";
    // first positional is the remote; the rest are refspecs
    for(const r of a.filter(x=>x&&x[0]!=="-").slice(1))
      if(!/^(\+?(HEAD:)?main|(HEAD:)?refs\/heads\/main|:.*)$/.test(r))return "refspec \x27"+r+"\x27 is not main. The owner works on main only: git push origin main."}
  return ""}
process.stdout.write(check(process.env.CMD))')"
[ -z "$why" ] || block main-only-push "$why"
exit 0
