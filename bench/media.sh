#!/bin/bash
# the video files the made-up provider serves
set -e; mkdir -p "$1"; cd "$1"; F="ffmpeg -y -loglevel error"
src() { echo "-f lavfi -i testsrc2=size=$1:rate=25 -f lavfi -i sine=frequency=$2:sample_rate=48000"; }
X="-c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 25 -keyint_min 25 -sc_threshold 0"; A="-c:a aac -b:a 96k -ac 2"
for i in 0 1 2; do $F $(src 640x360 $((300+i*200))) -t 60 $X -b:v 800k $A live$i.ts; mkdir -p hls-live$i; $F -i live$i.ts -c copy -f segment -segment_time 2 -segment_format mpegts hls-live$i/%d.ts; done
$F $(src 640x360 500) -t 30 -c:v libx265 -preset ultrafast -x265-params log-level=error:keyint=25 -pix_fmt yuv420p $A hevc.ts; mkdir -p hls-hevc; $F -i hevc.ts -c copy -f segment -segment_time 2 -segment_format mpegts hls-hevc/%d.ts
$F $(src 640x360 600) -t 40 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 25 -x264-params nal-hrd=cbr:filler=1 -b:v 25M -minrate 25M -maxrate 25M -bufsize 25M $A big.ts
$F -f lavfi -i sine=frequency=440 -t 60 $A radio.ts
$F $(src 640x360 440) -t 600 $X -b:v 700k $A -movflags +faststart film.mp4
$F $(src 640x360 440) -t 60 $X -b:v 700k $A -movflags +faststart ep.mp4
$F $(src 640x360 740) -t 900 $X -b:v 700k $A arc.ts
printf '1\n00:00:01,000 --> 00:05:00,000\nSwedish line\n' > sv.srt; printf '1\n00:00:01,000 --> 00:05:00,000\nEnglish line\n' > en.srt
$F $(src 640x360 440) -f lavfi -i sine=frequency=880:sample_rate=48000 -i sv.srt -i en.srt -t 300 -map 0 -map 1 -map 2 -map 3 -map 4 $X -b:v 700k -c:a:0 aac -c:a:1 ac3 -c:s srt -metadata:s:a:0 language=eng -metadata:s:a:1 language=swe -metadata:s:s:0 language=swe -metadata:s:s:1 language=eng multi.mkv
$F $(src 640x360 440) -t 120 -c:v mpeg4 -b:v 900k -c:a libmp3lame old.avi
$F $(src 640x360 440) -t 60 -c:v flv1 -b:v 900k -c:a libmp3lame -ar 44100 old.flv
$F -i hevc.ts -c copy hevc.mkv
$F $(src 640x360 440) -t 60 $X -b:v 700k -c:a eac3 -ac 6 dolby.mkv
$F $(src 640x360 600) -t 120 -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 25 -x264-params nal-hrd=cbr:filler=1 -b:v 40M -minrate 40M -maxrate 40M -bufsize 40M $A big.mkv
mkdir -p img; for i in $(seq 0 11); do $F -f lavfi -i "testsrc2=size=500x750:rate=1,hue=h=$((i*30))" -frames:v 1 -q:v 4 img/m$i.jpg; cp img/m$i.jpg img/s$i.jpg; $F -f lavfi -i "testsrc2=size=1280x720:rate=1,hue=h=$((i*30))" -frames:v 1 -q:v 4 img/b$i.jpg; $F -f lavfi -i "testsrc2=size=200x120:rate=1,hue=h=$((i*30))" -frames:v 1 img/c$i.jpg; done
ls -la | awk '{print $5,$9}'
