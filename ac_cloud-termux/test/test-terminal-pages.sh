#!/bin/sh
# Shared with the sibling terminal: settings parity, and the Playwright walk of the web build (ab_cloud-libs-shared/terminal-pages).
exec bash "$(cd "$(dirname "$0")/../.." && pwd)/ab_cloud-libs-shared/terminal-pages/test-terminal-pages.sh" "$(cd "$(dirname "$0")/.." && pwd)"
