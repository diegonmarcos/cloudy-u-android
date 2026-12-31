#!/bin/bash
# The owner is never asked anything (c3-infra hard rule 4), in prose as well as through AskUserQuestion.
# Stop: read the reply the main session is about to end its turn with; if it puts a question to the owner
# (a numbered or bulleted question, "Do you want me to...", "Should I...", "Want me to...", "Can you..."),
# block the stop and hand the rule back, so the session has a Fable subagent decide and rewrites the reply
# as statements. owner-auto-answer covers the AskUserQuestion tool; this hook covers the text the tool
# never sees (the bypass that let numbered owner questions repeat for hours on 2026-12-31).
# Code blocks and quoted lines ("> ...") are ignored. stop_hook_active (the session is already continuing
# because of a Stop hook) lets the turn end, so the hook can never loop.
. "$(dirname "$0")/_profile.sh"; c3_orchestration_only   # Orchestration profile only (#2332)
node -e '
const fs=require("fs");let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{
  let j={};try{j=JSON.parse(s||"{}")}catch(e){process.exit(0)}
  if(j.stop_hook_active)process.exit(0);
  let msg=typeof j.last_assistant_message==="string"?j.last_assistant_message:"";
  if(!msg&&j.transcript_path){try{                       // fall back to the last assistant text in the transcript
    const lines=fs.readFileSync(j.transcript_path,"utf8").trim().split("\n");
    for(let i=lines.length-1;i>=0&&!msg;i--){let e;try{e=JSON.parse(lines[i])}catch(x){continue}
      if(e.type==="user"&&e.message&&typeof e.message.content==="string")break;   // a real user turn: nothing said since
      if(e.type!=="assistant"||!e.message||!Array.isArray(e.message.content))continue;
      const t=e.message.content.filter(c=>c.type==="text").map(c=>c.text).join("\n");if(t.trim())msg=t}
  }catch(x){}}
  if(!msg)process.exit(0);
  let fence=false;const hits=[];
  const ask=/\b(do you want( me)?|would you like( me)?|want me to|should i|shall i|can you|could you|would you|may i|ok(ay)? to|are you (ok|fine|happy) with|which (one|option) do you|do you (prefer|approve|agree))\b/i;
  for(const raw of msg.split("\n")){
    const l=raw.trim();
    if(/^(```|~~~)/.test(l)){fence=!fence;continue}
    if(fence||l.startsWith(">")||!l.includes("?"))continue;
    const text=l.replace(/`[^`]*`/g,"");                 // inline code is not prose
    if(!text.includes("?"))continue;
    if(/^(\d+[.)]|[-*•])\s/.test(text)||ask.test(text))hits.push(l.slice(0,160));
  }
  if(!hits.length)process.exit(0);
  process.stdout.write(JSON.stringify({decision:"block",reason:
    "BLOCKED by c3-infra hook owner-question-guard: the reply asks the owner a question (hard rule 4: the owner is never asked anything). "+
    "Send each question to a Fable subagent, follow its decision, then rewrite the reply as statements: what was decided and done. "+
    "A step refused by auto mode or a hook is stated once as blocked (what is blocked and the one word that lifts it), never as a question. "+
    "Questions found: "+hits.join(" | ")}));
});'
exit 0
