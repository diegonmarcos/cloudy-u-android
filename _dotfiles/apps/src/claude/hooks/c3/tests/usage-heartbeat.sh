#!/bin/bash
# The #2219 name of this test; its checks live in agent-tracker.sh (#2330). Kept because a mirror run copies over .claude/hooks/c3 and deletes nothing there.
exec bash "$(dirname "$0")/agent-tracker.sh"
