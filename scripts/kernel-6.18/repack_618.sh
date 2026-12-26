#!/usr/bin/env bash
# Repack googlebook-nabu-v1.6 with Linux 6.18.39 (BakaSU + SuSFS + Droidspaces + nabu drivers)
set -euo pipefail

WS="/home/bm/AI agent/Antigravity/rom/Android/GooglebookOS"
REF="/home/bm/AI agent/Antigravity/rom/Android/googlebook-nabu-v1.6"
GBOS="$WS/refs/googlebook-nabu"
O=/mnt/gbos-out
W="$WS/work/repack"
OUT="$WS/work/out-images-6.18.39"

KREL=$(cat "$O/include/config/kernel.release")
KM="$O/staging/lib/modules/$KREL"
IMG="$O/arch/arm64/boot/Image"
DTB="$O/arch/arm64/boot/dts/qcom/sm8150-xiaomi-nabu.dtb"

[ -f "$IMG" ] && [ -f "$DTB" ] && [ -d "$KM" ] || { echo "Kernel artifacts missing!"; exit 1; }
rm -rf "$OUT"; mkdir -p "$OUT" "$W/bootk"

echo "== 1. Building boot.img (6.18.39 + BakaSU + SuSFS + Droidspaces) =="
eval "BKARGS=($(unpack_bootimg --boot_img "$REF/boot.img" --out "$W/bootk" --format=mkbootimg))"
gzip -9 -n -c "$IMG" > "$W/bootk/Image.gz"
for k in "${!BKARGS[@]}"; do
  [ "${BKARGS[$k]}" = --kernel ] && BKARGS[$((k + 1))]="$W/bootk/Image.gz"
done
mkbootimg "${BKARGS[@]}" -o "$OUT/boot.img"
ls -lh "$OUT/boot.img"

echo "== 2. Building vendor_boot.img (6.18.39 modules + depmod + nabu DTB) =="
VB_ROOT="$W/vb/ramdisk_618"
rm -rf "$VB_ROOT"; cp -a "$W/vb/ramdisk" "$VB_ROOT"
# Save original modules.load and modules.blocklist
cp "$VB_ROOT/lib/modules/modules.load" "$W/vb/orig_modules.load"
[ -f "$VB_ROOT/lib/modules/modules.blocklist" ] && cp "$VB_ROOT/lib/modules/modules.blocklist" "$W/vb/orig_modules.blocklist" || true

# Clean old 6.12 modules & versioned dir
rm -rf "$VB_ROOT/lib/modules"
mkdir -p "$VB_ROOT/lib/modules/$KREL"

# Copy all 6.18.39 modules EXCEPT vendor_dlkm-only modules (nt36523_ts.ko, spi-geni-qcom.ko)
while IFS= read -r m; do
  bn=$(basename "$m")
  case "$bn" in
    nt36523_ts.ko|spi-geni-qcom.ko) continue ;;
  esac
  install -m 644 "$m" "$VB_ROOT/lib/modules/$bn"
  ln -sf "../$bn" "$VB_ROOT/lib/modules/$KREL/$bn"
done < <(find "$KM" -name '*.ko' -type f | sort)

# Run depmod on a clean staging tree to generate accurate 6.18.39 modules.dep / alias / softdep
DMOD="$W/vb/depmod_root"
rm -rf "$DMOD"; mkdir -p "$DMOD/lib/modules/$KREL"
cp -a "$VB_ROOT/lib/modules/"*.ko "$DMOD/lib/modules/$KREL/"
cp "$O/modules.order" "$O/modules.builtin" "$DMOD/lib/modules/$KREL/" 2>/dev/null || true
depmod -b "$DMOD" -F "$O/System.map" "$KREL"

# Convert modules.dep to Android flat /lib/modules/<name>.ko format
python3 - "$DMOD/lib/modules/$KREL/modules.dep" "$VB_ROOT/lib/modules/modules.dep" <<'PY'
import os, sys
src, dst = sys.argv[1], sys.argv[2]
out = []
for line in open(src):
    line = line.strip()
    if not line: continue
    lhs, rhs = line.split(":", 1)
    lhs = "/lib/modules/" + os.path.basename(lhs.strip())
    deps = [" ".join("/lib/modules/" + os.path.basename(d) for d in rhs.split())]
    out.append(f"{lhs}: {deps[0]}".rstrip() + "\n")
open(dst, "w").writelines(out)
PY
cp "$DMOD/lib/modules/$KREL/modules.alias" "$VB_ROOT/lib/modules/modules.alias"
cp "$DMOD/lib/modules/$KREL/modules.softdep" "$VB_ROOT/lib/modules/modules.softdep"
# Also mirror metadata inside versioned dir
for mf in modules.dep modules.alias modules.softdep; do
  ln -sf "../$mf" "$VB_ROOT/lib/modules/$KREL/$mf"
done
# Restore modules.load (filtered to existing .ko in 6.18.39)
: > "$VB_ROOT/lib/modules/modules.load"
while IFS= read -r m; do
  bn=$(basename "$m")
  [ -f "$VB_ROOT/lib/modules/$bn" ] && echo "$bn" >> "$VB_ROOT/lib/modules/modules.load"
done < "$W/vb/orig_modules.load"
[ -f "$W/vb/orig_modules.blocklist" ] && cp "$W/vb/orig_modules.blocklist" "$VB_ROOT/lib/modules/modules.blocklist"
ln -sf "../modules.load" "$VB_ROOT/lib/modules/$KREL/modules.load"

echo "vendor_boot 6.18.39 modules: $(ls -1 "$VB_ROOT/lib/modules/"*.ko | wc -l), modules.load: $(wc -l < "$VB_ROOT/lib/modules/modules.load")"

# Pack vendor_ramdisk.cpio.gz
(cd "$VB_ROOT" && find . | sort | cpio -o -H newc --owner=0:0 2>/dev/null | gzip -9 -n) > "$W/vb/vendor_ramdisk_618.cpio.gz"
eval "VBARGS=($(cat "$W/vb/mkbootimg_args.txt"))"
for k in "${!VBARGS[@]}"; do
  [ "${VBARGS[$k]}" = --vendor_ramdisk ] && VBARGS[$((k + 1))]="$W/vb/vendor_ramdisk_618.cpio.gz"
  [ "${VBARGS[$k]}" = --dtb ] && VBARGS[$((k + 1))]="$DTB"
done
mkbootimg "${VBARGS[@]}" --vendor_boot "$OUT/vendor_boot.img"
ls -lh "$OUT/vendor_boot.img"

echo "== 3. Updating system_dlkm & vendor_dlkm and rebuilding super.img =="
# Extract erofs metadata from original partitions
for p in system_dlkm vendor_dlkm; do
  python3 -I "$GBOS/scripts/erofs_meta.py" "$W/parts/${p}_b.img" > "$W/${p}_meta.json"
done

# Update vendor_dlkm (spi-geni-qcom.ko + nt36523_ts.ko)
for bn in spi-geni-qcom.ko nt36523_ts.ko; do
  m=$(find "$KM" -name "$bn" -type f | head -1)
  [ -n "$m" ] || { echo "Missing $bn for vendor_dlkm!"; exit 1; }
  install -m 644 "$m" "$W/vendor_dlkm/lib/modules/$bn"
done

# Update system_dlkm (replace all existing .ko with 6.18.39 builds, remove obsolete ones)
DMOD_S="$W/sysdlkm_depmod"
rm -rf "$DMOD_S"; mkdir -p "$DMOD_S/lib/modules/$KREL"
kept=0; removed=0
while IFS= read -r f; do
  bn=$(basename "$f")
  m=$(find "$KM" -name "$bn" -type f | head -1 || true)
  if [ -n "$m" ]; then
    install -m 644 "$m" "$f"
    cp -a "$m" "$DMOD_S/lib/modules/$KREL/$bn"
    kept=$((kept + 1))
  else
    rm -f "$f"
    removed=$((removed + 1))
  fi
done < <(find "$W/system_dlkm/lib/modules" -maxdepth 1 -name '*.ko' -type f)
depmod -b "$DMOD_S" -F "$O/System.map" "$KREL"
python3 - "$DMOD_S/lib/modules/$KREL/modules.dep" "$W/system_dlkm/lib/modules/modules.dep" <<'PY'
import os, sys
src, dst = sys.argv[1], sys.argv[2]
out = []
for line in open(src):
    line = line.strip()
    if not line: continue
    lhs, rhs = line.split(":", 1)
    lhs = "/system_dlkm/lib/modules/" + os.path.basename(lhs.strip())
    deps = " ".join("/system_dlkm/lib/modules/" + os.path.basename(d) for d in rhs.split())
    out.append(f"{lhs}: {deps}".rstrip() + "\n")
open(dst, "w").writelines(out)
PY
cp "$DMOD_S/lib/modules/$KREL/modules.alias" "$W/system_dlkm/lib/modules/modules.alias"
cp "$DMOD_S/lib/modules/$KREL/modules.softdep" "$W/system_dlkm/lib/modules/modules.softdep"
echo "system_dlkm: kept=$kept removed_obsolete=$removed"

# Rebuild EROFS images for system_dlkm and vendor_dlkm
for p in system_dlkm vendor_dlkm; do
  python3 -I "$GBOS/scripts/build_erofs.py" --root "$W/$p" --meta "$W/${p}_meta.json" --out "$W/${p}_new.img" | tail -2
done

# Rebuild super.img (sparse)
SIZE=$((0x220000000)); GRP=$((SIZE - 4*1024*1024))
args=(--metadata-size 65536 --super-name super --metadata-slots 3 --virtual-ab --sparse --device "super:$SIZE"
      --group "google_dynamic_partitions_a:$GRP" --group "google_dynamic_partitions_b:$GRP")
for p in system system_ext product vendor system_dlkm vendor_dlkm; do
  f="$W/parts/${p}_b.img"; [ -f "$W/${p}_new.img" ] && f="$W/${p}_new.img"
  args+=(--partition "${p}_b:readonly:$(stat -c %s "$f"):google_dynamic_partitions_b" --image "${p}_b=$f"
         --partition "${p}_a:readonly:0:google_dynamic_partitions_a")
done
lpmake "${args[@]}" --output "$OUT/super.img"
ls -lh "$OUT/boot.img" "$OUT/vendor_boot.img" "$OUT/super.img"
echo "=== ALL 6.18.39 IMAGES BUILT SUCCESSFULLY ==="
