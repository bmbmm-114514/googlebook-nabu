#!/usr/bin/env bash
set -euo pipefail
WS="/home/bm/AI agent/Antigravity/rom/Android/GooglebookOS"
K=/mnt/gbos-src
O=/mnt/gbos-out

mountpoint -q "$K" || sudo mount --bind "$WS/kernel/common-6.18" "$K"
mountpoint -q "$O" || sudo mount --bind "$WS/work/out-6.18" "$O"

export CC="ccache clang"
export HOSTCC="ccache clang"
MK=(make -C "$K" O="$O" ARCH=arm64 LLVM=1 LLVM_IAS=1 CC="ccache clang" HOSTCFLAGS="-Wno-error" LOCALVERSION="-android17-6-gbos-nabu")

if [ ! -f "$O/.config" ] || [ "${RECONFIG:-0}" = "1" ]; then
  "${MK[@]}" gki_defconfig
  mkdir -p "$O/frags"
  cp "$WS/refs/googlebook-nabu/scripts/kernel/nabu_gki.fragment" "$O/frags/"
  cp "$WS/work/droidspaces.fragment" "$O/frags/"
  cp "$WS/work/bakasu_susfs.fragment" "$O/frags/"
  "$K/scripts/kconfig/merge_config.sh" -m -O "$O" "$O/.config" \
    "$K/arch/arm64/configs/db845c_gki.fragment" \
    "$O/frags/nabu_gki.fragment" \
    "$O/frags/droidspaces.fragment" \
    "$O/frags/bakasu_susfs.fragment" >/dev/null
  # Ensure localversion, clean self-signing, and disable -Werror for Clang 23
  "$K/scripts/config" --file "$O/.config" \
    -d LOCALVERSION_AUTO \
    -d WERROR \
    -e MODULE_SIG \
    -e MODULE_SIG_ALL \
    -e PSTORE \
    -e PSTORE_RAM \
    -e PSTORE_CONSOLE \
    -e PSTORE_PMSG
  "${MK[@]}" olddefconfig >/dev/null
fi

for c in USER_NS PID_NS SYSVIPC IPC_NS DEVTMPFS CFS_BANDWIDTH CGROUP_PIDS KSU KSU_SUSFS RUST ANDROID_BINDER_IPC; do
  grep -q "^CONFIG_$c=y" "$O/.config" || { echo "MISSING CONFIG_$c"; exit 1; }
done
echo "All key configs verified!"

if [ $# -eq 0 ]; then
  set -- Image modules qcom/sm8150-xiaomi-nabu.dtb
fi
time "${MK[@]}" -j"$(nproc)" "$@"
echo "Kernel release: $(cat "$O/include/config/kernel.release")"
