#!/usr/bin/env bash
# Installs ebx-privacy into the FastTrack workspace served by Tomcat (default: FT 6.3 RC): copies the module next to the
# other custom modules, compiles it into its target/classes and writes the Tomcat context if it is missing.
# A new context hot-deploys (autoDeploy); changed classes need a Tomcat restart.
#   EBX_WORKSPACE=<workspace>/ebx-ps-fasttrack tools/install.sh
set -euo pipefail
repo="$(cd "$(dirname "$0")/.." && pwd)"
ws="${EBX_WORKSPACE:-$HOME/Fasttrack/Test 6.3.0/FT 6.3 RC/Workspace/ebx-ps-fasttrack}"
server="$ws/ebx-ps-fasttrack-server"
[[ -f "$server/lib/ebx-lib.jar" ]] || { echo "No EBX server under $server" >&2; exit 2; }
dest="$ws/ebx-privacy"
mkdir -p "$dest"
rsync -a --delete --exclude target "$repo/ebx-privacy/" "$dest/"
EBX_LIB_DIR="$server/lib" "$repo/build.sh" "$dest/target/classes" > "$repo/tools/.last-build.log" 2>&1 || { cat "$repo/tools/.last-build.log"; exit 1; }
tail -1 "$repo/tools/.last-build.log"
ctx="$server/conf/Catalina/localhost/ebx-privacy.xml"
if [[ ! -f "$ctx" ]]; then
	cat > "$ctx" <<'XML'
<Context path="/ebx-privacy" docBase="${catalina.base}/../ebx-privacy/src/main/webapp" reloadable="false">
    <Resources>
        <PostResources className="org.apache.catalina.webresources.DirResourceSet" webAppMount="/WEB-INF/classes" base="${catalina.base}/../ebx-privacy/target/classes"/>
    </Resources>
</Context>
XML
	echo "context written: $ctx"
fi
echo "installed in $dest; a new context is picked up by Tomcat on its own; changed classes need a restart"
