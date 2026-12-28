#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
assets=../../app/src/main/res/drawable-nodpi
for tier in 'master 4096' 'hd 1920' 'small 960';do
    read -r name width <<< "$tier"
    magick NiteOwl-Approved-Skyline.png -filter Lanczos -resize "${width}x" -define webp:lossless=true "$assets/vegas_panorama_$name.webp"
done
