#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
a=design/premium226
r=app/src/main/res/drawable-nodpi
m=$(mktemp -d)
trap 'rm -rf "$m"' EXIT
# Registered photo layers are downsampled with the same scale on both axes.
magick "$a/photo0.jpg" -resize 1920x -crop 945x694+0+66 +repage "$m/left.png"
magick "$a/photo0.jpg" -resize 1920x -crop 775x694+1145+66 +repage "$m/paris.png"
magick -size 775x1 xc:black -sparse-color barycentric '0,0 black 50,0 white' -resize 775x694! "$m/mask1.png"
magick "$m/paris.png" "$m/mask1.png" -alpha off -compose CopyOpacity -composite "$m/paris-alpha.png"
magick -size 1650x694 xc:black "$m/left.png" -geometry +0+0 -composite "$m/paris-alpha.png" -geometry +882+0 -composite "$m/west.png"
magick -size 1650x1 xc:white -sparse-color barycentric '1550,0 white 1649,0 black' -resize 1650x694! "$m/mask2.png"
magick "$m/west.png" "$m/mask2.png" -alpha off -compose CopyOpacity -composite "$m/west-alpha.png"
magick "$a/strip.jpg" -resize 4600x -crop 3270x694+0+1290 +repage "$m/east.png"
# Clip only the real observation tower silhouette. The foreground always belongs to the panorama.
magick "$a/tower2.jpg" -resize 1024x -alpha set \( +clone -alpha extract -fill black -colorize 100 -fill white -draw "polygon 516,57 522,61 527,145 539,152 560,162 570,179 563,194 553,206 548,221 542,245 542,332 545,407 553,467 560,533 500,533 506,460 510,397 515,328 515,251 508,225 494,205 481,188 478,176 486,161 511,150" -blur 0x0.7 \) -alpha off -compose CopyOpacity -composite -crop 100x480+475+54 +repage "$m/strat-only.png"
magick -size 4096x694 xc:'#0c0915' "$m/east.png" -geometry +888+0 -compose Over -composite "$m/west-alpha.png" -geometry +0+0 -composite "$m/strat-only.png" -geometry +3850+27 -composite "$m/base.png"
# A short, softened reflection band carries the water line continuously under the city.
magick "$m/base.png" -crop 4096x73+0+620 +repage -flip -motion-blur 0x3+90 -blur 0x1 -evaluate multiply .61 "$m/reflections.png"
magick "$m/base.png" -crop 4096x680+0+0 +repage "$m/reflections.png" -append \( -size 1x753 gradient:'#160437-#390c49' -resize 4096x753! \) -compose Screen -composite -strip "$m/graded.png"
for item in 'master 4096 94' 'hd 1920 93' 'small 960 92'; do
 read -r level width quality <<< "$item"
 magick "$m/graded.png" -resize "${width}x" -sampling-factor 4:4:4 -quality "$quality" "$r/vegas_panorama_$level.jpg"
done
magick "$m/graded.png" -resize 1250x "$a/panorama-preview.jpg"
