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
find "services/$name" -type f -exec sed -i "s/__NAME__/$name/g; s/__PACKAGE__/$package/g" {} +
sed -i "s|^\( *\)<!-- services:.*|\1<module>services/$name</module>\n&|" pom.xml
# Line lengths depend on the name, so format the result.
./mvnw -q -ntp -pl "services/$name" -am spotless:apply || {
  echo "created services/$name, but formatting failed; fix the error, then run:" >&2
  echo "  ./mvnw -pl services/$name -am spotless:apply" >&2
  exit 1
}
echo "created services/$name"
