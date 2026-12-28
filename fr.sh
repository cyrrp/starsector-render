#!/bin/sh
set -eu
cd -- "$(dirname -- "$0")"
exec ./jre_linux/bin/java @fr.linux.vmparams "$@"
