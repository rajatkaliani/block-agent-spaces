#!/usr/bin/env bash
# Development aid: prints member signatures of the classes listed in tools/ci/api-classes.txt
# from the compile classpath. Delete api-classes.txt to switch this step off.
set -uo pipefail
list="tools/ci/api-classes.txt"
jars="$(find "$HOME/.gradle" .gradle -name '*.jar' 2>/dev/null | grep -E -i 'minecraft|fabric-(client-gametest|rendering|model|resource|transitive|api-base|networking|events-interaction)' | tr '\n' ':')"
echo "classpath jars: $(echo "$jars" | tr ':' '\n' | wc -l)"
echo "$jars" | tr ':' '\n' | sed 's|.*/||' | sort -u | head -80
while read -r line; do
  [ -z "$line" ] && continue
  case "$line" in
    \#*) continue ;;
    find:*)
      pattern="${line#find:}"
      echo "=== find $pattern"
      for jar in $(echo "$jars" | tr ':' ' '); do unzip -Z1 "$jar" 2>/dev/null | grep -E "$pattern" || true; done | sort -u | head -80
      ;;
    cat:*)
      spec="${line#cat:}"; jarPattern="${spec%%!*}"; entry="${spec#*!}"
      for jar in $(find "$HOME/.gradle" .gradle -name '*.jar' 2>/dev/null | grep -E "$jarPattern" | head -1); do echo "=== $jar!$entry"; unzip -p "$jar" "$entry" 2>&1 | head -200; done
      ;;
    private:*) echo "=== ${line#private:}"; javap -p -cp "$jars" "${line#private:}" 2>&1 | head -400 ;;
    *) echo "=== $line"; javap -cp "$jars" "$line" 2>&1 | head -700 ;;
  esac
done < "$list"
