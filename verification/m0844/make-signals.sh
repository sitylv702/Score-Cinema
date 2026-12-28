#!/bin/sh
# Synthetic, local black, neutral gray and white patches at the indicated signal levels.
set -eu
cd "$(dirname "$0")"
mkdir -p signals
common="color=c=black:s=320x180:r=24:d=0.25,drawbox=x=106:y=0:w=106:h=180:t=fill:color=gray,drawbox=x=212:y=0:w=108:h=180:t=fill:color=white"
for range in limited full;do
 ffmpeg -loglevel error -y -filter_threads 1 -f lavfi -i "$common" -vf "scale=in_range=tv:out_range=$range:out_color_matrix=bt709,setparams=range=$range:color_primaries=bt709:color_trc=bt709:colorspace=bt709" \
   -c:v libx264 -x264-params colorprim=bt709:transfer=bt709:colormatrix=bt709 -threads 1 -preset fast -crf 12 -pix_fmt yuv420p -color_range "$range" -color_primaries bt709 -colorspace bt709 -color_trc bt709 -movflags +faststart+write_colr "signals/sdr-$range.mp4"
done
ffmpeg -loglevel error -y -filter_threads 1 -f lavfi -i "$common" -vf format=yuv420p10le,setparams=range=tv:color_primaries=bt2020:color_trc=smpte2084:colorspace=bt2020nc -c:v libx265 -threads 1 -preset fast -crf 12 -tag:v hvc1 \
  -x265-params 'colorprim=bt2020:transfer=smpte2084:colormatrix=bt2020nc:pools=none:frame-threads=1:log-level=error:hdr10=1:repeat-headers=1:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)L(10000000,1):max-cll=1000,400' -color_range tv -color_primaries bt2020 -colorspace bt2020nc -color_trc smpte2084 -movflags +faststart+write_colr signals/hdr10.mp4
for sample in signals/*.mp4; do
 ffprobe -loglevel error -select_streams v:0 -show_entries stream=codec_name,profile,width,height,color_space,color_range,color_transfer,color_primaries -of csv "$sample"
done
