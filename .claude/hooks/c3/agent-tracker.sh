#!/usr/bin/env bash
# #2330 THE agent tracker: publishes every Claude session, every subagent and the fleet's other agents to Cloud C3 Stores > Agents (and AGI > Agents).
# Full design (events, payload, privacy, API, states, UI): skills/c3-infra/rules/agent-tracker.md.
#   agent-tracker.sh                                     hook mode, the Claude Code hook JSON on stdin: SessionStart, UserPromptSubmit, Stop, SessionEnd,
#                                                        SubagentStart, SubagentStop, PostToolUse, PreToolUse(Agent)
#   agent-tracker.sh external <agent> <id> [status]      a non-Claude agent (hermes, goose, ...): status started | working (default) | waiting | ended
# PRIVACY: only ids, the event, the tool NAME, agent type, model, repo name, host, times and the Agent call's description (redacted, 80 characters, #2388)
# leave the machine. Never a prompt, any other tool input, a tool output, file content, environment value or token. Transcript and metadata files are read on
# the host only (#2435: the subagent's description, and whether it ended its turn to wait on its own background command).
# NEVER blocks and never fails the session: the work is detached, curl is time-bounded, the exit code is always 0 and nothing is printed.
# Activity (PostToolUse) is throttled to one post per agent per AGENT_TRACKER_MIN_INTERVAL seconds (default 60). Transport and auth: ai-usage-post.sh post
# (mesh first, then the public leg with a scoped bearer on curl's stdin). AI_USAGE_SYNC=1 runs in the foreground (tests), AI_USAGE_STATE = state dir.
set -u
[ -z "${C3_BEACON_CHILD:-}" ] || exit 0   # the usage beacon's own idle CLI and auth probes are not agent sessions
HERE="$(cd "$(dirname "$0")" 2>/dev/null && pwd)"
STATE="${AI_USAGE_STATE:-${XDG_RUNTIME_DIR:-${TMPDIR:-/tmp}}}"
MIN="${AGENT_TRACKER_MIN_INTERVAL:-60}"
case "$MIN" in ""|*[!0-9]*) MIN=60;; esac
MODE="${1:-hook}"
IN=""
[ "$MODE" = external ] || IN="$(cat 2>/dev/null || true)"

safe() { printf '%s' "$1" | tr -c 'A-Za-z0-9._:-' '_' | cut -c1-"${2:-96}"; }
text() { printf '%s' "$1" | tr -c 'A-Za-z0-9 ._:[]-' '_' | cut -c1-80; }

# #2388 token shapes (those of no-secrets-commit.sh, plus bearer, URL credentials and any long opaque run), then only characters that need no JSON escaping
redact() {
    printf '%s' "$1" | LC_ALL=C sed -E \
        -e 's/-----BEGIN [A-Z ]*PRIVATE KEY-----.*/[redacted]/' \
        -e 's/(AKIA[0-9A-Z]{16}|gh[pousr]_[A-Za-z0-9]{16,}|github_pat_[A-Za-z0-9_]{20,}|xox[abprs]-[A-Za-z0-9-]{10,}|sk-[A-Za-z0-9_-]{16,}|eyJ[A-Za-z0-9._-]{16,})/[redacted]/g' \
        -e 's/([Bb][Ee][Aa][Rr][Ee][Rr]) +[^ ]{8,}/\1 [redacted]/g' \
        -e 's/([Pp][Aa][Ss][Ss]([Ww][Oo]?[Rr]?[Dd])|[Ss][Ee][Cc][Rr][Ee][Tt]|[Tt][Oo][Kk][Ee][Nn]|[Aa][Pp][Ii][_-]?[Kk][Ee][Yy]) *[:=] *[^ ]+/\1=[redacted]/g' \
        -e 's#://[^/@ ]+@#://[redacted]@#g' \
        -e 's/[A-Za-z0-9+=]{32,}/[redacted]/g' \
        | LC_ALL=C tr -c 'A-Za-z0-9 ._:#(),/+=@&[]-' '_' | cut -c1-80
}

# #2388 SubagentStart carries no description and PreToolUse(Agent) no agent_id: the description waits in a per-session queue and the next subagent of that
# type takes it. Both run before the hook detaches, so parallel spawns keep their order; an entry nobody took in 120 s (a blocked call) is dropped.
stash() { # <agent type> <description>
    printf '%s\t%s\t%s\n' "$(date +%s)" "$1" "$2" >> "$QUEUE"
}
take() { # <agent type> -> the oldest waiting description
    [ -f "$QUEUE" ] || return 0
    (
        ! command -v flock >/dev/null 2>&1 || flock -w 2 9
        : > "$QUEUE.new"
        awk -F'\t' -v t="$1" -v min="$(( $(date +%s) - 120 ))" -v keep="$QUEUE.new" '$1 < min {next} !got && $2 == t {print $3; got = 1; next} {print >> keep}' "$QUEUE"
        mv -f "$QUEUE.new" "$QUEUE"
    ) 9>"$QUEUE.lock"
}

# The top-level string fields of the hook JSON, nothing nested: a key inside tool_input or tool_response is never read (the one exception: describe).
read_hook() {
    ev=""; sid=""; aid=""; atype=""; tool=""; cwd=""; model=""; title=""; trans=""; atrans=""
    if command -v jq >/dev/null 2>&1; then
        IFS=$'\x1f' read -r ev sid aid atype tool cwd model title trans atrans < <(printf '%s' "$IN" | jq -r '
            [.hook_event_name, .session_id, .agent_id, .agent_type, .tool_name, .cwd, .model, .session_title, .transcript_path, .agent_transcript_path]
            | map(if type == "string" then gsub("[\u0000-\u001f]"; " ") else "" end) | join("\u001f")' 2>/dev/null)
    else   # no jq: read only what stands before the first nested tool object
        local head="${IN%%\"tool_input\"*}"; head="${head%%\"tool_response\"*}"
        field() { local v; case "$head" in *"\"$1\":\""*) v="${head#*\"$1\":\"}";; *"\"$1\": \""*) v="${head#*\"$1\": \"}";; *) return 0;; esac; printf '%s' "${v%%\"*}"; }
        ev="$(field hook_event_name)"; sid="$(field session_id)"; aid="$(field agent_id)"; atype="$(field agent_type)"
        tool="$(field tool_name)"; cwd="$(field cwd)"; model="$(field model)"; title="$(field session_title)"
    fi
}

# #2435 The subagent's OWN record, written by Claude Code beside its transcript: exact by agent id. The queue above matches by type only, and parallel spawns
# start in any order, so it swapped the names of agents of one type.
own_transcript() {
    local t="$atrans"
    [ -n "$t" ] || { [ -n "$trans" ] && t="${trans%.jsonl}/subagents/agent-$aid.jsonl"; }
    [ -z "$t" ] || printf '%s' "$t"
}
own_name() {
    local t d; t="$(own_transcript)"; t="${t%.jsonl}.meta.json"
    [ -f "$t" ] && command -v jq >/dev/null 2>&1 || return 0
    d="$(jq -r '.description | if type == "string" then gsub("[\u0000-\u001f]"; " ") else "" end' "$t" 2>/dev/null)"
    [ -z "$d" ] || redact "$d"
}
# #2435 A subagent that ends its turn to wait on its own background command fires SubagentStop, yet it is not over. True when its transcript shows such a command
# with no completion notice, and it has not handed its report back.
waiting() {
    local t id; t="$(own_transcript)"
    [ -f "$t" ] || return 1
    ! tail -n 6 "$t" | grep -q '"type":"tool_use","id":"[^"]*","name":"SubagentHandback"' || return 1
    for id in $(grep -oE '"(content|text)":"Command (running in background with ID: |was [^"]{0,60}moved to the background \(ID: )[A-Za-z0-9]+' "$t" | sed 's/.*ID: //' | sort -u); do
        grep -q "<task-id>$id</task-id>\|Successfully stopped task: $id" "$t" || return 0
    done
    return 1
}
# #2435 At the session's Stop, the subagents still in flight, as Claude Code's task registry lists them (the field is absent on older CLIs: nothing is sent).
running_agents() {
    command -v jq >/dev/null 2>&1 || return 0
    printf '%s' "$IN" | jq -c 'if (.background_tasks | type) == "array" then [.background_tasks[] | select(.type == "subagent" and (.status // "running") == "running") | .id
        | strings | gsub("[^A-Za-z0-9._:-]"; "_") | .[0:96]] | .[0:300] else empty end' 2>/dev/null
}

# The one tool-input field ever read (#2388): the Agent tool's description, with subagent_type only to match it to its SubagentStart (never sent from here).
# Without jq nothing is read.
describe() {
    local type desc
    IFS=$'\x1f' read -r type desc < <(printf '%s' "$IN" | jq -r '.tool_input | [.subagent_type // "general-purpose", .description]
        | map(if type == "string" then gsub("[\u0000-\u001f]"; " ") else "" end) | join("\u001f")' 2>/dev/null)
    [ -n "$desc" ] || return 0
    stash "$(safe "$type")" "$(redact "$desc")"
}

# only the last path segment of the remote leaves the host, never the URL (it may embed a credential)
repo_of() {
    local r; r="$(git -C "$1" config --get remote.origin.url 2>/dev/null)"
    r="${r%/}"; r="${r%.git}"; r="${r##*/}"; r="${r##*:}"
    [ -n "$r" ] || { r="${1%/}"; r="${r##*/}"; }
    [ -z "$r" ] || safe "$r"
}

track() {
    local kind=session agent=claude status="" ended="" started="" name="" running="" now repo dir stamp prev=0
    now="$(date +%s)"
    if [ "$MODE" = external ]; then
        kind=external; agent="$(safe "${2:-}" 32)"; sid="$(safe "${3:-}")"; status="${4:-working}"
        aid=""; atype=""; tool=""; model=""; cwd="$PWD"; title=""
        [ -n "$agent" ] && [ -n "$sid" ] || return 0
        case "$status" in started) started=$now;; working|waiting) ;; ended) ended=true;; *) return 0;; esac
        dir="$cwd"
    else
        [ -n "$sid" ] || return 0
        case "$ev" in
            SessionStart)     status=started; started=$now; aid=""; atype=""; name="$title" ;;
            UserPromptSubmit) status=working; aid=""; atype="" ;;
            Stop)             status=waiting; aid=""; atype=""; running="$(running_agents)" ;;
            SessionEnd)       status=ended; ended=true; aid=""; atype="" ;;
            SubagentStart)    [ -n "$aid" ] || return 0; status=started; started=$now; name="$DESC" ;;
            # Claude Code's own internal agents fire SubagentStop with an empty agent_type: not a subagent of this session
            SubagentStop)     [ -n "$aid" ] && [ -n "$atype" ] || return 0
                              if waiting; then status=waiting; else status=completed; ended=true; fi ;;
            PostToolUse)      status=working ;;
            *) return 0 ;;
        esac
        [ -z "$aid" ] || kind=subagent
        if [ "$kind" = subagent ]; then dir="${cwd:-${CLAUDE_PROJECT_DIR:-$PWD}}"; else dir="${CLAUDE_PROJECT_DIR:-${cwd:-$PWD}}"; fi
        stamp="$STATE/claude-agent-tracker.$sid.${aid:-main}.stamp"
        if [ "$ev" = PostToolUse ]; then
            [ -f "$stamp" ] && read -r prev < "$stamp" 2>/dev/null
            case "$prev" in ""|*[!0-9]*) prev=0;; esac
            [ $(( now - prev )) -ge "$MIN" ] || return 0
            echo "$now" > "$stamp" 2>/dev/null || true   # stamped first, so parallel tool calls post once
            [ -z "$aid" ] || name="$(own_name)"          # corrects a row named from the queue before the record was written
        else
            tool=""
            case "$ev" in SubagentStop|SessionEnd) rm -f "$stamp" 2>/dev/null ;; esac
        fi
    fi
    repo="$(repo_of "$dir")"
    # every interpolated value is sanitised above or here, so the JSON needs no escaping
    local body host
    host="$(safe "${AI_USAGE_HOST:-$(hostname 2>/dev/null || echo host)}" 40)"
    body="{\"source\":\"hook\",\"schema\":2,\"kind\":\"$kind\",\"host\":\"$host\",\"session_id\":\"$sid\",\"agent\":\"$agent\",\"observed_at\":$now,\"status\":\"$status\""
    [ "$kind" != subagent ] || body="$body,\"parent_session_id\":\"$sid\",\"agent_id\":\"$aid\""
    [ -z "$atype" ] || body="$body,\"agent_type\":\"$(safe "$atype")\""
    # a subagent's name is the description, already redacted and safe
    [ -z "$name" ]  || { [ "$kind" = subagent ] || name="$(text "$name")"; body="$body,\"name\":\"$name\""; }
    [ -z "$repo" ]  || body="$body,\"repo\":\"$repo\""
    [ -z "$model" ] || body="$body,\"model\":\"$(text "$model")\""
    [ -z "$tool" ]  || body="$body,\"tool\":\"$(safe "$tool")\""
    [ -z "$started" ] || body="$body,\"started_at\":$started"
    [ -z "$ended" ] || body="$body,\"ended\":true"
    [ -z "$running" ] || body="$body,\"running_agents\":$running"
    [ -f "$HERE/ai-usage-post.sh" ] && printf '%s}' "$body" | bash "$HERE/ai-usage-post.sh" post
}

DESC=""
if [ "$MODE" != external ]; then
    read_hook 2>/dev/null
    sid="$(safe "$sid")"; aid="$(safe "$aid")"
    if [ -n "$sid" ]; then
        QUEUE="$STATE/claude-agent-tracker.$sid.desc"
        case "$ev" in
            SubagentStart) [ -z "$aid" ] || { DESC="$(own_name)"; [ -n "$DESC" ] || DESC="$(take "$(safe "$atype")" 2>/dev/null)"; } ;;
            PreToolUse)    [ "$tool" != Agent ] || describe >/dev/null 2>&1; exit 0 ;;
            SessionEnd)    rm -f "$QUEUE" "$QUEUE.lock" 2>/dev/null ;;
        esac
    fi
fi

if [ "${AI_USAGE_SYNC:-0}" = "1" ]; then track "$@" >/dev/null 2>&1
else ( track "$@" ) </dev/null >/dev/null 2>&1 & disown 2>/dev/null
fi
exit 0
