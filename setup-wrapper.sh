#!/usr/bin/env bash
# Jalankan sekali di mesin lokal untuk menghasilkan gradle-wrapper.jar yang asli
set -e
if ! command -v gradle &> /dev/null; then
  echo "Gradle belum terinstall. Install dulu: https://gradle.org/install/"
  exit 1
fi
gradle wrapper --gradle-version 8.7
echo "Wrapper siap. Sekarang bisa: ./gradlew assembleDebug"
