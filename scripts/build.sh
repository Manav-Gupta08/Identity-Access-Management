#!/bin/sh
# Builds the console, packages it with the backend into one file, iam.jar, and prints where it is.
# Tests and static analysis run separately; docs/TESTING.md lists the commands.
set -eu

cd "$(dirname "$0")/.."
(
  cd frontend
  npm ci --no-audit --no-fund --loglevel=error
  npm run --silent build -- --logLevel warn
)
# Built files have new names after each change, and Maven would keep the previous ones.
rm -rf backend/target/classes/console
mvn --quiet --batch-mode --file backend/pom.xml package -DskipTests
echo "Built backend/target/iam.jar"
