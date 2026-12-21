#!/usr/bin/env bash
# Regenerate the bundled non-commercial pet. Source and terms in docs/third-party/dafeiyu.md.
set -euo pipefail
source_dir=${1:?Pass the upstream dsh-pet/assets/webm directory}
root=$(cd "$(dirname "$0")/.." && pwd)
out="$root/ui/assets/pets/dafeiyu"
poster="$root/uikit/src/main/res/drawable-nodpi"
mkdir -p "$out" "$poster"
tmp=$(mktemp -d)
trap 'rm -f "$tmp/clip.webp"; rmdir "$tmp"' EXIT

# Keep the same centre and foot line across clips. Remove nearly invisible VP9
# alpha noise at the edges without flattening translucent bubbles or shadows.
filters="crop=384:360,scale=192:180:flags=bicubic,format=yuva420p,lut=a='if(lt(val,12),0,if(gt(val,244),255,val))'"
clip() {
    local key=$1 source=$2 start=$3 end=$4 speed=$5 fps=$6
    "${FFMPEG:-ffmpeg}" -nostdin -y -v error -c:v libvpx-vp9 -i "$source_dir/$source.webm" \
        -vf "trim=start=$start:end=$end,setpts=(PTS-STARTPTS)/$speed,fps=$fps,$filters" \
        -c:v libwebp_anim -quality 72 -loop 0 "$tmp/clip.webp"
    webpmux -set bgcolor 0,0,0,0 "$tmp/clip.webp" -o "$out/$key.webp"
}

# Action, source, in/out points in seconds, playback speed and frame rate.
clip idle '待机呼吸休闲' 0 5 1 12
clip wave '点击回应-元气挥手' 0.45 8.2 1.85 16
clip happy '点击回应-开心跃动' 0.6 7.5 1.65 16
clip shy '点击回应-害羞惊讶' 0.25 6.85 1.65 16
clip laugh '点击回应-挠痒咯咯笑' 0 6.55 1.6 16
clip pout '点击回应-傲娇生气' 0 9.95 1.8 15
clip drag '被鼠标拖拽悬空反馈' 1.25 6.5 1.25 15
clip run '原地左转奔跑' 2.2 4.05 1 16
clip thinking '工作状态-思考冒泡' 0.35 9.95 1.6 12
clip working '工作状态-忙碌点按' 0.55 9.95 1.5 12
clip waiting '工作状态-原地踱步张望' 0.5 9.95 1.55 12
clip success '工作状态-雀跃庆祝' 0.45 6.7 1.65 16
clip failure '工作状态-垂头叹气冒汗' 0.1 4.9 1.25 15
clip sorting '工作状态-清点归档' 0.24 7.15 1.5 12
clip bubbles '鲸鱼吐泡泡特效' 0 7.4 1.3 12
clip cube '原地专心玩魔方' 0 9.95 1.35 12
clip stretch '超大伸懒腰' 0 9 1.35 12
clip nap '打瞌睡被惊醒' 0 8.85 1.25 12
clip sing '悠闲哼歌' 0 9.95 1.35 12
clip sleep '睡觉-循环' 1 7.5 1 10
clip doze '睡觉-开始' 0 4.9 1.5 15
clip wake '睡觉-起来' 4.35 9.95 1.55 16
clip collision '碰撞回应-眩晕扶额' 0 5.1 1.8 16
clip rice '吃白饭' 0 9.95 1.4 12
clip dance '轻快摇摆舞' 0 9.95 1.35 15
clip whale '蓝鲸现世' 0 8.5 1.35 15

"${FFMPEG:-ffmpeg}" -nostdin -y -v error -c:v libvpx-vp9 -i "$source_dir/待机呼吸休闲.webm" \
    -vf "$filters" -frames:v 1 -c:v libwebp -quality 88 "$poster/pet_default.webp"
