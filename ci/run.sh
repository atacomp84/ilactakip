#!/usr/bin/env bash
# run.sh emulator|cold: seçilen denemeyi çalıştırır, çıktısını shots/ içine de yazar.
mkdir -p shots
"./ci/$1.sh" 2>&1 | tee "shots/$1.txt"
exit "${PIPESTATUS[0]}"
