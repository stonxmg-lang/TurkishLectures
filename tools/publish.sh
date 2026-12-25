#!/bin/bash
# ينشر الـAPK اللي اتبنى واتجرّب في mustafa-stonx/turkish-lectures-build لكل الناس، والتطبيق بيعرضه عليهم كتحديث.
# الاستخدام: tools/publish.sh 0.7 "الجديد في النسخة"
set -euo pipefail
V=v$1; NOTES=$2; T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
GH_TOKEN=$(gh auth token -u mustafa-stonx) gh release download "$V" -R mustafa-stonx/turkish-lectures-build -p TurkishLectures.apk -D "$T"
B=$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/* | sort -V | tail -1)
INFO=$("$B/aapt" dump badging "$T/TurkishLectures.apk"); CERT=$("$B/apksigner" verify --print-certs "$T/TurkishLectures.apk" 2>/dev/null)
echo "${INFO%%$'\n'*}"
grep -q "versionName='$1'" <<< "$INFO" || { echo "رقم النسخة جوه الـAPK مش $1"; exit 1; }
grep -q 9b23e20729e1bdeb0a036f017f193051c1ca2c5549019acf225666fef8550064 <<< "$CERT" || { echo "التوقيع مختلف: التحديث مش هيركب"; exit 1; }
export GH_TOKEN=$(gh auth token -u stonxmg-lang)
gh release create "$V" "$T/TurkishLectures.apk" -R stonxmg-lang/TurkishLectures --target main --title "تعلم التركية $V" --notes "$NOTES" --latest
