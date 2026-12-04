#!/bin/bash
# Stops the distribution that env/start.sh started, with the script it ships,
# and reports what it logged as an error while it ran.
#
#   env/stop.sh [work directory]
set -uo pipefail

work=${1:-"$(dirname "$0")/../.work/distribution"}
cd "$work" || exit 0

export BROWSER=/bin/true
if [ -f shutdown-cadenzaflow.sh ]; then
  sh ./shutdown-cadenzaflow.sh || true
elif [ -f shutdown.sh ]; then
  ./shutdown.sh || true
fi

# The tests make one job fail on purpose (its expression names the bean
# e2eBeanThatDoesNotExist), and a browser that leaves a page drops the requests
# the page still waits for: the server then logs an error with a
# ClientAbortException in its stack trace. Every other error in the log is a
# finding. An error is read with the lines that belong to it, which end where
# the next line starts with a date.
logs=$(ls server/apache-tomcat-*/logs/* logs/* run-console.log 2>/dev/null)
errors=""
if [ -n "$logs" ]; then
  errors=$(awk '
    function report() { if (!aborted) { printf "%s", found }; found = ""; aborted = 0 }
    FNR == 1 { report() }
    /^[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9][T ]/ { report() }
    /^[0-9][0-9]-[^ -]+-[0-9][0-9][0-9][0-9] / { report() }
    /(^|[^A-Za-z])(SEVERE|ERROR)([^A-Za-z]|$)/ { found = found $0 "\n" }
    /ClientAbortException/ { aborted = 1 }
    END { report() }
  ' $logs 2>/dev/null | grep -v 'e2eBeanThatDoesNotExist' || true)
fi
if [ -n "$errors" ]; then
  echo "errors in the log of the distribution:"
  echo "$errors" | head -n 40
  exit 1
fi
echo "no unexpected errors in the log of the distribution"
