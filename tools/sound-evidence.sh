#!/usr/bin/env bash
# Makes PR evidence for the mod's own sounds (#249). A GIF cannot carry sound, so each sound gets
#   <out>/<name>-spectrogram.png   a spectrogram of the whole sound (ffmpeg showspectrumpic)
#   <out>/<name>.mp4               a spectrum scrolling over a waveform, with the sound itself, so it can be listened to
# <name> is the sound's path under assets/deepcharter/sounds with the slash made a dash (ambient-surface_loop).
# Publish the files with tools/pr-media.sh <pr> <out>/*.
#
# Usage: tools/sound-evidence.sh <out-dir> [sound ...]
#   sound   a path as in tools/sounds/recipes.py (ambient/surface_loop). Default: every sound under ambient/ and hymn/.
#
#        tools/sound-evidence.sh --mix <out-dir> <name> <seconds> <loop>[=volume],... <sound>[=volume]@<second>,...
# Makes <out>/<name>.mp4 as above of a mix: the loops throughout, and each sound at its second, at the volumes given
# (1 with none), as the game plays them together. For example the beat of layer 7 over a drill that turns (#2813):
#   tools/sound-evidence.sh --mix build/mix beat-over-drill 26 pod/engine_drill_down_loop=0.7 \
#       ambient/layer_7_beat@2,ambient/layer_7_beat@14
set -euo pipefail

root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
sounds=$root/src/main/resources/assets/deepcharter/sounds

mix() { # mix <out-dir> <name> <seconds> <loops> <sounds>
  local out=$1 name=$2 seconds=$3 inputs=() chain="" labels="" n=0 part path volume at
  local -a loops shots
  IFS=, read -ra loops <<<"$4"
  IFS=, read -ra shots <<<"$5"
  for part in "${loops[@]}" "${shots[@]}"; do
    at=0
    if [[ $part == *@* ]]; then
      at=${part##*@}
      part=${part%@*}
    else
      inputs+=(-stream_loop -1)
    fi
    path=${part%%=*}
    volume=1
    [[ $part != *=* ]] || volume=${part#*=}
    [[ -f $sounds/$path.ogg ]] || { echo "error: no shipped sound $path (looked for $sounds/$path.ogg)" >&2; exit 1; }
    inputs+=(-i "$sounds/$path.ogg")
    chain+="[$n:a]aresample=48000,aformat=channel_layouts=stereo,volume=$volume,adelay=$at"
    chain+="s:all=1[a$n];"
    labels+="[a$n]"
    n=$((n + 1))
  done
  mkdir -p "$out"
  # normalize=0: the volumes stay as the game has them, and a sum over full scale is an error of the mix to hear.
  ffmpeg -v error -nostdin -y "${inputs[@]}" -filter_complex \
    "${chain}${labels}amix=inputs=$n:normalize=0,atrim=0:$seconds,asplit=3[out][spec][wave];[spec]showspectrum=s=1280x400:slide=scroll:scale=log:fscale=log:legend=0[s];[wave]showwaves=s=1280x140:mode=cline:colors=white[w];[s][w]vstack,format=yuv420p[v]" \
    -map "[v]" -map "[out]" -c:v libx264 -preset veryfast -crf 24 -c:a aac -b:a 160k -t "$seconds" -movflags +faststart "$out/$name.mp4"
  echo "made $out/$name.mp4"
}

if [[ ${1-} == --mix ]]; then
  [[ $# -eq 6 ]] || { echo "usage: $0 --mix <out-dir> <name> <seconds> <loops> <sounds>" >&2; exit 2; }
  command -v ffmpeg >/dev/null 2>&1 || { echo "error: ffmpeg is required" >&2; exit 1; }
  mix "${@:2}"
  exit
fi
if [[ $# -lt 1 ]]; then
  echo "usage: $0 <out-dir> [sound ...]" >&2
  exit 2
fi
out=$1
shift
if ! command -v ffmpeg >/dev/null 2>&1; then
  echo "error: ffmpeg is required" >&2
  exit 1
fi

names=("$@")
if [[ ${#names[@]} -eq 0 ]]; then
  for file in "$sounds"/ambient/*.ogg "$sounds"/hymn/*.ogg; do
    relative=${file#"$sounds"/}
    names+=("${relative%.ogg}")
  done
fi
for name in "${names[@]}"; do
  if [[ ! -f $sounds/$name.ogg ]]; then
    echo "error: no shipped sound $name (looked for $sounds/$name.ogg)" >&2
    exit 1
  fi
done

mkdir -p "$out"
for name in "${names[@]}"; do
  flat=${name//\//-}
  ffmpeg -v error -nostdin -y -i "$sounds/$name.ogg" \
    -lavfi "showspectrumpic=s=1200x400:legend=1:scale=log:fscale=log" -frames:v 1 "$out/$flat-spectrogram.png"
  ffmpeg -v error -nostdin -y -i "$sounds/$name.ogg" \
    -filter_complex "[0:a]asplit[spec][wave];[spec]showspectrum=s=1280x400:slide=scroll:scale=log:fscale=log:legend=0[s];[wave]showwaves=s=1280x140:mode=cline:colors=white[w];[s][w]vstack,format=yuv420p[v]" \
    -map "[v]" -map 0:a -c:v libx264 -preset veryfast -crf 24 -c:a aac -b:a 128k -shortest -movflags +faststart "$out/$flat.mp4"
  echo "made $out/$flat.mp4 and $flat-spectrogram.png"
done
