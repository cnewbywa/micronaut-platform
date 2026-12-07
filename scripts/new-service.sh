#!/usr/bin/env bash
# Creates services/<name> from the template and adds it to the reactor.
set -euo pipefail
cd "$(dirname "$0")/.."

name=${1:-}
[[ $name =~ ^[a-z][a-z0-9]*(-[a-z0-9]+)*$ ]] || { echo "usage: $0 <name>, e.g. post-service" >&2; exit 2; }
[[ ! -e services/$name ]] || { echo "services/$name already exists" >&2; exit 1; }
package=${name%-service}
package=${package//-/}

mkdir -p services
cp -R template "services/$name"
while IFS= read -r -d '' dir; do
  mv "$dir" "${dir%/__PACKAGE__}/$package"
done < <(find "services/$name" -type d -name __PACKAGE__ -print0)
# No "sed -i": GNU and BSD take it differently. Writing back into the file keeps its mode.
replace() { cat "$1.new" >"$1" && rm "$1.new"; }
while IFS= read -r -d '' file; do
  sed "s/__NAME__/$name/g; s/__PACKAGE__/$package/g" "$file" >"$file.new"
  replace "$file"
done < <(find "services/$name" -type f -print0)
# The new module goes just before the marker, with the same indentation.
awk -v module="services/$name" '/<!-- services:/ { match($0, /^ */)
  print substr($0, 1, RLENGTH) "<module>" module "</module>" } { print }' pom.xml >pom.xml.new
replace pom.xml
# Line lengths depend on the name, so format the result.
./mvnw -q -ntp -pl "services/$name" -am spotless:apply || {
  echo "created services/$name, but formatting failed; fix the error, then run:" >&2
  echo "  ./mvnw -pl services/$name -am spotless:apply" >&2
  exit 1
}
echo "created services/$name"
