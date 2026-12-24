#!/bin/bash
# Blocks staging by sweep (#2303): git add -A / --all / . and git commit -a / -am pick up other agents' files.
# Words are read shell-aware: quoted text (commit messages, echo) and heredoc bodies are not commands; the
# argument of `sh -c` / `bash -c` / `flock -c` (and a heredoc fed to a shell) is.
. "$(dirname "$0")/_lib.sh"
case "$CMD" in *git*) ;; *) exit 0 ;; esac
why="$(CMD="$CMD" node -e '
const SH=/(^|\/)(sh|bash|zsh|dash)$/;
function segs(s){ // [words] per simple command; a heredoc body is kept on its segment
  const out=[];let w=[],cur=null,i=0,docs=[];
  const word=()=>{if(cur!==null){w.push(cur);cur=null}};
  const end=()=>{word();if(w.length)out.push(w);w=[]};
  while(i<s.length){const c=s[i];
    if(c==="\x27"){const j=s.indexOf("\x27",i+1),e=j<0?s.length:j;cur=(cur||"")+s.slice(i+1,e);i=e+1;continue}
    if(c==="\""){cur=cur||"";for(i++;i<s.length&&s[i]!=="\"";i++){if(s[i]==="\\"&&i+1<s.length)i++;cur+=s[i]}i++;continue}
    if(c==="\\"){if(s[i+1]!=="\n")cur=(cur||"")+(s[i+1]||"");i+=2;continue}
    if(c==="#"&&cur===null){while(i<s.length&&s[i]!=="\n")i++;continue}
    const h=c==="<"&&s[i+1]==="<"&&s[i+2]!=="<"&&/^<<-?[ \t]*(["\x27]?)([A-Za-z0-9_]+)\1/.exec(s.slice(i));
    if(h){word();docs.push({tag:h[2],seg:w});i+=h[0].length;continue}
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
    const sub=w[i],a=w.slice(i+1),dd=a.indexOf("--"),opts=dd<0?a:a.slice(0,dd);
    if(sub==="add"||sub==="stage"){
      if(opts.some(x=>x==="--all"||x==="--no-ignore-removal"||/^-[a-zA-Z]*A/.test(x)))return "git add -A / --all";
      if(a.some(x=>/^(\.|\.\/|:\/)$/.test(x)))return "git add ."}
    if(sub==="commit")for(let k=0;k<opts.length;k++){const x=opts[k];
      if(x==="--all")return "git commit --all";
      if(/^--(message|file|author|date|template|reuse-message|reedit-message|fixup|squash|trailer)$/.test(x)){k++;continue}
      if(!/^-[^-]/.test(x))continue;
      for(let j=1;j<x.length;j++){if(x[j]==="a")return "git commit -a / -am";
        if("mFCctSu".includes(x[j])){if(j===x.length-1&&"mFCct".includes(x[j]))k++;break}}}
  }
  return ""}
process.stdout.write(check(process.env.CMD))')"
[ -z "$why" ] || block no-git-add-all "$why stages every change in the tree, including other agents' files. Name explicit paths only: git add -- <file>... then git commit -F <msgfile> -- <file>..."
exit 0
