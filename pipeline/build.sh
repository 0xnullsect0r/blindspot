#!/usr/bin/env bash
# Blindspot region-pack pipeline: host-side wrapper around the builder image.
# See pipeline/README.md. Usage: pipeline/build.sh <command> [args]
#
#   image                         build the builder and camera-job images
#   test                          run the pytest suite in the builder image
#   us-pbf                        download the US OSM data (merged into src/us/us.osm.pbf)
#   admins                        build the Valhalla admin DB from the US PBF (needs us-pbf)
#   us-tiles [BUILD_ID]           build the US-wide Valhalla tileset (runs us-pbf first)
#   region <slug> [args...]       build one state pack (args go to `python -m blindspot_pipeline region`)
#   zip                           build us/zip.sqlite
#   index                         write index.json for every pack under out/packs
#   fixture                       rebuild the McMinnville fixture pack into pipeline/fixtures/mcminnville
#   publish <slug>... [--zip]     rsync packs (+ us/zip.sqlite, index.json) to the web host
#   verify <pack dir>...          check signatures and hashes against keys/pack-key.pub
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_ROOT="${BUILD_ROOT:-$HOME/blindspot-build}"
KEY="${BLINDSPOT_SIGNING_KEY:-$HOME/.config/blindspot/pack-signing.key}"
IMAGE="${BUILDER_IMAGE:-blindspot-builder:latest}"
JOB_IMAGE="${JOB_IMAGE:-blindspot-cameras:latest}"
WEB_HOST="${WEB_HOST:-root@10.83.6.10}"
WEB_DEST="${WEB_DEST:-/srv/downloads/blindspot/packs}"
JOB_UID="${JOB_UID:-10001}"
GHOSTKIT_FEED="${GHOSTKIT_FEED:-$HOME/Projects/ghost-kit/feeds/ghostkit-cameras.geojson}"
# US OSM source. Geofabrik throttles hard from some networks; openstreetmap.fr's four US
# regions are a drop-in (merged with osmium). Set US_PBF_SOURCE=geofabrik to use us-latest.
US_PBF_SOURCE="${US_PBF_SOURCE:-osmfr}"

mkdir -p "$BUILD_ROOT"/{src,work,out/packs,logs}

run() {
  local mounts=(-v "$BUILD_ROOT:/build" -v "$HERE:/pipeline:ro")
  [[ -f "$KEY" ]] && mounts+=(-v "$KEY:/keys/pack-signing.key:ro")
  if [[ -f "$GHOSTKIT_FEED" ]]; then
    mounts+=(-v "$GHOSTKIT_FEED:/feeds/ghostkit-cameras.geojson:ro")
    set -- -e GHOSTKIT_FEED=/feeds/ghostkit-cameras.geojson "$@"
  elif [[ -n "${GHOSTKIT_FEED:-}" ]]; then
    set -- -e GHOSTKIT_FEED -e GHOSTKIT_TOKEN "$@"
  fi
  docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -e PYTHONPATH=/pipeline \
    "${mounts[@]}" -w /build "$@"
}

cmd="${1:-}"; shift || true
case "$cmd" in
  image)
    docker build -t "$IMAGE" "$HERE"
    docker build -t "$JOB_IMAGE" -f "$HERE/cameras_job/Dockerfile" "$HERE"
    ;;
  test)
    run --entrypoint python3 "$IMAGE" -m pytest -q /pipeline/tests -p no:cacheprovider
    ;;
  us-pbf)
    # Fetch the US OSM data and merge it into src/us/us.osm.pbf.
    mkdir -p "$BUILD_ROOT/src/us"
    out="$BUILD_ROOT/src/us/us.osm.pbf"
    [[ -f "$out" ]] && { echo "have $out"; exit 0; }
    if [[ "$US_PBF_SOURCE" == geofabrik ]]; then
      curl -fSL -C - -o "$out.part" https://download.geofabrik.de/north-america/us-latest.osm.pbf && mv "$out.part" "$out"
    else
      parts=()
      for r in us-west us-midwest us-northeast us-south; do
        f="$BUILD_ROOT/src/us/$r.osm.pbf"
        [[ -f "$f" ]] || { curl -fSL -C - -o "$f.part" "https://download.openstreetmap.fr/extracts/north-america/$r-latest.osm.pbf" && mv "$f.part" "$f"; } &
        parts+=("/build/src/us/$r.osm.pbf")
      done
      wait
      # The regions are cut at different times, so objects on their borders can appear in two
      # versions; time-filter (no time = now) keeps only the newest version of each object.
      run --entrypoint bash "$IMAGE" -c 'osmium merge -H -f pbf -o - "$@" | osmium time-filter -F pbf - -o /build/src/us/us.osm.pbf.part.pbf --overwrite' _ "${parts[@]}"
      mv "$out.part.pbf" "$out"
    fi
    ;;
  admins)
    # Valhalla admin DB (countries + states) from the whole-US PBF; state extracts can't make it.
    mkdir -p "$BUILD_ROOT/work/admins"
    run --entrypoint bash "$IMAGE" -c 'valhalla_build_config --mjolnir-admin /build/work/admins/admins.sqlite > /build/work/admins/valhalla.json && valhalla_build_admins -c /build/work/admins/valhalla.json /build/src/us/us.osm.pbf'
    sqlite3 "$BUILD_ROOT/work/admins/admins.sqlite" "SELECT admin_level, count(*) FROM admins GROUP BY 1"
    ;;
  us-tiles)
    id="${1:-$(date -u +%Y-%m-%d)}"
    "$0" us-pbf
    admin=(); [[ -f "$BUILD_ROOT/work/admins/admins.sqlite" ]] && admin=(--admin-db /build/work/admins/admins.sqlite)
    # /usr/bin/time -v reports wall time and peak RSS of the whole build.
    run --entrypoint /usr/bin/time "$IMAGE" -v python3 -m blindspot_pipeline valhalla \
      --work "/build/work/us-$id" --build-id "$id" --pbf /build/src/us/us.osm.pbf "${admin[@]}" \
      2>&1 | tee "$BUILD_ROOT/logs/us-tiles-$id.log"
    ln -sfn "us-$id" "$BUILD_ROOT/work/us-latest"
    ;;
  region)
    slug="$1"; shift
    admin=(); [[ -f "$BUILD_ROOT/work/admins/admins.sqlite" ]] && admin=(--admin-db /build/work/admins/admins.sqlite)
    run "$IMAGE" region "$slug" --work /build/work --out /build/out/packs "${admin[@]}" "$@" \
      2>&1 | tee "$BUILD_ROOT/logs/region-$slug-$(date -u +%Y%m%dT%H%M).log"
    ;;
  zip)
    run "$IMAGE" zip --out /build/out/packs/us/zip.sqlite --cache /build/work/census
    ;;
  index)
    run "$IMAGE" index --packs /build/out/packs
    ;;
  fixture)
    # McMinnville, Oregon: ~15 km box, own small Valhalla build (from a clip of Oregon).
    pbf="$BUILD_ROOT/src/oregon-latest.osm.pbf"
    [[ -f "$pbf" ]] || { curl -fSL -o "$pbf.part" https://download.geofabrik.de/north-america/us/oregon-latest.osm.pbf && mv "$pbf.part" "$pbf"; }
    rm -rf "$BUILD_ROOT/work/mcminnville" "$BUILD_ROOT/out/fixture"
    admin=(); [[ -f "$BUILD_ROOT/work/admins/admins.sqlite" ]] && admin=(--admin-db /build/work/admins/admins.sqlite)
    run "$IMAGE" region mcminnville "${admin[@]}" --name "McMinnville (fixture)" \
      --bbox=-123.30,45.14,-123.11,45.28 --margin-km 2 --clip --pbf /build/src/oregon-latest.osm.pbf \
      --maxzoom "${FIXTURE_MAXZOOM:-15}" --work /build/work --out /build/out/fixture "$@"
    rm -rf "$HERE/fixtures/mcminnville"
    mkdir -p "$HERE/fixtures"
    cp -r "$BUILD_ROOT/out/fixture/mcminnville" "$HERE/fixtures/mcminnville"
    rm -rf "$HERE/fixtures/mcminnville/previous"
    du -sh "$HERE/fixtures/mcminnville"
    ;;
  verify)
    args=()
    for d in "$@"; do args+=("$(cd "$d" && pwd)"); done
    docker run --rm -v /:/host:ro -e PYTHONPATH=/pipeline -v "$HERE:/pipeline:ro" "$IMAGE" \
      verify --pub /pipeline/keys/pack-key.pub "${args[@]/#//host}"
    ;;
  publish)
    with_zip=0; slugs=()
    for a in "$@"; do [[ "$a" == --zip ]] && with_zip=1 || slugs+=("$a"); done
    ssh "$WEB_HOST" "df -h $(dirname "$WEB_DEST") | tail -1; mkdir -p '$WEB_DEST/.incoming'"
    for slug in "${slugs[@]}"; do
      src="$BUILD_ROOT/out/packs/$slug"
      [[ -f "$src/manifest.json" ]] || { echo "no pack at $src" >&2; exit 1; }
      "$0" verify "$src"
      # Upload to .incoming (resumable), then swap on the server: current -> previous/, new in
      # place, manifest + signature last so a reader never sees a manifest without its files.
      rsync -a --partial --info=progress2 --exclude previous/ \
        "$src/" "$WEB_HOST:$WEB_DEST/.incoming/$slug/"
      ssh "$WEB_HOST" bash -s -- "$WEB_DEST" "$slug" "$JOB_UID" <<'REMOTE'
set -euo pipefail
dest="$1"; slug="$2"; uid="$3"; inc="$dest/.incoming/$slug"; cur="$dest/$slug"
mkdir -p "$cur"
if [[ -f "$cur/manifest.json" ]]; then
  rm -rf "$cur/.prev-new"; mkdir "$cur/.prev-new"
  find "$cur" -mindepth 1 -maxdepth 1 ! -name previous ! -name .prev-new -exec mv -t "$cur/.prev-new" {} +
  rm -rf "$cur/previous"; mv "$cur/.prev-new" "$cur/previous"
fi
for f in valhalla.tar basemap.pmtiles search.sqlite cameras.geojson.gz; do mv -f "$inc/$f" "$cur/$f"; done
mv -f "$inc/manifest.json.sig" "$cur/manifest.json.sig"
mv -f "$inc/manifest.json" "$cur/manifest.json"
rm -rf "$inc"
chown -R "$uid:$uid" "$cur"; chmod -R u+rwX,go+rX,go-w "$cur"
echo "published $slug: $(du -sh "$cur" | cut -f1) (incl. previous)"
REMOTE
    done
    "$0" index
    if [[ $with_zip == 1 ]]; then
      ssh "$WEB_HOST" "mkdir -p '$WEB_DEST/us'"
      rsync -a --partial "$BUILD_ROOT/out/packs/us/zip.sqlite" "$WEB_HOST:$WEB_DEST/us/zip.sqlite"
    fi
    rsync -a --partial "$BUILD_ROOT/out/packs/index.json" "$WEB_HOST:$WEB_DEST/index.json"
    # Only <region>/ dirs belong to the job uid (it writes its delta/status there); the packs
    # root keeps its owner.
    ssh "$WEB_HOST" "chmod -R go+rX '$WEB_DEST' && rmdir '$WEB_DEST/.incoming' 2>/dev/null; ls -la '$WEB_DEST'"
    ;;
  *)
    sed -n '2,17p' "$0"; exit 2 ;;
esac
