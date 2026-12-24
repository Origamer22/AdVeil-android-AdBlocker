#!/usr/bin/env bash
# AdVeil — Standalone Opaque-Box APK Binary Verification Harness
#
# Verifies compiled debug & release APKs using Android SDK build-tools
# (aapt2, apksigner, zipalign, dexdump) and standard POSIX/GNU coreutils only.
#
# Exit codes:
#   0  All verification checks passed (or --help displayed)
#   1  One or more APK verification checks failed
#   2  Invalid CLI usage, missing ANDROID_HOME/build-tools, or missing binary

set -uo pipefail

# ---------------------------------------------------------------------------
# Constants (Frozen Contract: PROJECT.md & TEST_INFRA.md)
# ---------------------------------------------------------------------------
readonly EXPECTED_PACKAGE="com.adveil.app"
readonly EXPECTED_APP_LABEL="AdVeil"
readonly EXPECTED_MIN_SDK="26"
readonly EXPECTED_TARGET_SDK="35"
readonly EXPECTED_LAUNCHABLE_ACTIVITY="com.adveil.app.ui.MainActivity"
readonly EXPECTED_SERVICE_CLASS="com.adveil.app.service.AdVeilAccessibilityService"
readonly EXPECTED_SERVICE_PERMISSION="android.permission.BIND_ACCESSIBILITY_SERVICE"
readonly EXPECTED_SERVICE_ACTION="android.accessibilityservice.AccessibilityService"
readonly EXPECTED_SERVICE_META_NAME="android.accessibilityservice"
readonly EXPECTED_CONFIG_RES_NAME="xml/accessibility_service_config"
readonly FALLBACK_CONFIG_PATH="res/xml/accessibility_service_config.xml"
readonly MIN_APK_BYTES=102400

readonly REQUIRED_ACTIVITIES=(
    "com.adveil.app.ui.MainActivity"
    "com.adveil.app.ui.AppFilterActivity"
    "com.adveil.app.ui.SettingsActivity"
    "com.adveil.app.ui.SimulatedAdActivity"
    "com.adveil.app.ui.SimulatedAdPlayerActivity"
)

readonly FORBIDDEN_PERMISSIONS=(
    "android.permission.INTERNET"
    "android.permission.QUERY_ALL_PACKAGES"
    "android.permission.SYSTEM_ALERT_WINDOW"
    "android.permission.RECORD_AUDIO"
)

readonly REQUIRED_RELEASE_DEX_DESCRIPTORS=(
    "Lcom/adveil/app/service/AdVeilAccessibilityService;"
    "Lcom/adveil/app/ui/MainActivity;"
    "Lcom/adveil/app/ui/AppFilterActivity;"
    "Lcom/adveil/app/ui/SettingsActivity;"
    "Lcom/adveil/app/ui/SimulatedAdActivity;"
    "Lcom/adveil/app/ui/SimulatedAdPlayerActivity;"
)

# ---------------------------------------------------------------------------
# Anchor default APK paths to repository root regardless of caller CWD
# ---------------------------------------------------------------------------
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd -P)"
DEFAULT_DEBUG_APK="$REPO_ROOT/app/build/outputs/apk/debug/app-debug.apk"
DEFAULT_RELEASE_APK="$REPO_ROOT/app/build/outputs/apk/release/AdVeil-release.apk"

usage() {
    cat <<EOF
Usage: $(basename -- "${BASH_SOURCE[0]}") [OPTIONS] [debug_apk [release_apk]]

Opaque-box binary verification for AdVeil debug and release APKs.

Options:
  --debug <path>      Path to debug APK
                      (default: $DEFAULT_DEBUG_APK)
  --release <path>    Path to release APK
                      (default: $DEFAULT_RELEASE_APK)
  -h, --help          Show this help message and exit 0

Environment:
  ANDROID_HOME        Android SDK root directory (default: /opt/android-sdk)

Exit codes:
  0  All verification checks passed
  1  One or more APK verification checks failed
  2  CLI usage error or missing toolchain dependency
EOF
}

die_usage() {
    printf 'ERROR: %s\n\n' "$1" >&2
    usage >&2
    exit 2
}

die_env() {
    printf 'ERROR: %s\n' "$1" >&2
    exit 2
}

# ---------------------------------------------------------------------------
# CLI Argument Parsing
# ---------------------------------------------------------------------------
DEBUG_APK=""
RELEASE_APK=""
DEBUG_SET=0
RELEASE_SET=0
POSITIONALS=()

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help)
            usage
            exit 0
            ;;
        --debug)
            [[ $# -ge 2 && -n "$2" ]] || die_usage "Option --debug requires a non-empty path argument."
            (( DEBUG_SET == 0 )) || die_usage "Option --debug specified more than once."
            DEBUG_APK="$2"
            DEBUG_SET=1
            shift 2
            ;;
        --debug=*)
            val="${1#--debug=}"
            [[ -n "$val" ]] || die_usage "Option --debug= requires a non-empty path argument."
            (( DEBUG_SET == 0 )) || die_usage "Option --debug specified more than once."
            DEBUG_APK="$val"
            DEBUG_SET=1
            shift
            ;;
        --release)
            [[ $# -ge 2 && -n "$2" ]] || die_usage "Option --release requires a non-empty path argument."
            (( RELEASE_SET == 0 )) || die_usage "Option --release specified more than once."
            RELEASE_APK="$2"
            RELEASE_SET=1
            shift 2
            ;;
        --release=*)
            val="${1#--release=}"
            [[ -n "$val" ]] || die_usage "Option --release= requires a non-empty path argument."
            (( RELEASE_SET == 0 )) || die_usage "Option --release specified more than once."
            RELEASE_APK="$val"
            RELEASE_SET=1
            shift
            ;;
        --)
            shift
            while [[ $# -gt 0 ]]; do
                POSITIONALS+=("$1")
                shift
            done
            ;;
        -*)
            die_usage "Unknown option: $1"
            ;;
        *)
            POSITIONALS+=("$1")
            shift
            ;;
    esac
done

if (( ${#POSITIONALS[@]} > 2 )); then
    die_usage "Too many positional arguments (expected at most 2: [debug_apk [release_apk]], got ${#POSITIONALS[@]})."
fi

if (( ${#POSITIONALS[@]} >= 1 )); then
    (( DEBUG_SET == 0 )) || die_usage "Debug APK specified via both --debug and positional argument."
    [[ -n "${POSITIONALS[0]}" ]] || die_usage "Positional debug_apk path must not be empty."
    DEBUG_APK="${POSITIONALS[0]}"
    DEBUG_SET=1
fi

if (( ${#POSITIONALS[@]} == 2 )); then
    (( RELEASE_SET == 0 )) || die_usage "Release APK specified via both --release and positional argument."
    [[ -n "${POSITIONALS[1]}" ]] || die_usage "Positional release_apk path must not be empty."
    RELEASE_APK="${POSITIONALS[1]}"
    RELEASE_SET=1
fi

if (( DEBUG_SET == 0 )); then
    DEBUG_APK="$DEFAULT_DEBUG_APK"
fi
if (( RELEASE_SET == 0 )); then
    RELEASE_APK="$DEFAULT_RELEASE_APK"
fi

# ---------------------------------------------------------------------------
# Toolchain & Environment Discovery
# ---------------------------------------------------------------------------
for req_cmd in stat awk grep mktemp sort find; do
    if ! command -v "$req_cmd" >/dev/null 2>&1; then
        die_env "Required system utility '$req_cmd' not found in PATH."
    fi
done

if ! command -v java >/dev/null 2>&1 && [[ ! -x "${JAVA_HOME:-}/bin/java" ]]; then
    die_env "Required runtime 'java' not found in PATH or JAVA_HOME/bin (needed by apksigner)."
fi

SDK_ROOT="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS_BASE="$SDK_ROOT/build-tools"
BUILD_TOOLS_DIR=""

if [[ -d "$BUILD_TOOLS_BASE/35.0.0" ]]; then
    BUILD_TOOLS_DIR="$BUILD_TOOLS_BASE/35.0.0"
elif [[ -d "$BUILD_TOOLS_BASE" ]]; then
    LATEST_BT="$(find "$BUILD_TOOLS_BASE" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' 2>/dev/null | sort -V | tail -n 1)"
    if [[ -n "$LATEST_BT" ]]; then
        BUILD_TOOLS_DIR="$BUILD_TOOLS_BASE/$LATEST_BT"
    fi
fi

if [[ -z "$BUILD_TOOLS_DIR" || ! -d "$BUILD_TOOLS_DIR" ]]; then
    die_env "Android build-tools directory not found under '$BUILD_TOOLS_BASE' (ANDROID_HOME='$SDK_ROOT')."
fi

for sdk_tool in aapt2 apksigner zipalign dexdump; do
    if [[ ! -x "$BUILD_TOOLS_DIR/$sdk_tool" ]]; then
        die_env "Required Android build-tools binary '$sdk_tool' not found or not executable in '$BUILD_TOOLS_DIR'."
    fi
done

AAPT2="$BUILD_TOOLS_DIR/aapt2"
APKSIGNER="$BUILD_TOOLS_DIR/apksigner"
ZIPALIGN="$BUILD_TOOLS_DIR/zipalign"
DEXDUMP="$BUILD_TOOLS_DIR/dexdump"

# ---------------------------------------------------------------------------
# Temporary Workspace & Cleanup Trap
# ---------------------------------------------------------------------------
TEMP_WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/verify_apk_XXXXXX")" || die_env "Failed to create temporary workspace."
cleanup() {
    rm -rf -- "$TEMP_WORK_DIR"
}
trap cleanup EXIT

# ---------------------------------------------------------------------------
# Check Accumulators & Reporting Helpers
# ---------------------------------------------------------------------------
PASS_COUNT=0
FAIL_COUNT=0
FAILURES=()

record_pass() {
    local label="$1"
    local msg="$2"
    (( PASS_COUNT += 1 ))
    printf '  [PASS] [%s] %s\n' "$label" "$msg"
}

record_fail() {
    local label="$1"
    local msg="$2"
    (( FAIL_COUNT += 1 ))
    FAILURES+=("[$label] $msg")
    printf '  [FAIL] [%s] %s\n' "$label" "$msg"
}

trim_ws() {
    local s="$1"
    s="${s#"${s%%[![:space:]]*}"}"
    s="${s%"${s##*[![:space:]]}"}"
    printf '%s' "$s"
}

is_xml_bool_true() {
    local v="$1"
    [[ "$v" == "true" || "$v" == "(type 0x12)0xffffffff" ]]
}

# ---------------------------------------------------------------------------
# Check 1: Existence & Minimum Size (> 100 KiB = 102400 bytes)
# Returns 0 if file exists & is readable (so Checks 2-7 may proceed), else 1.
# ---------------------------------------------------------------------------
check_existence_and_size() {
    local label="$1"
    local apk="$2"

    if [[ ! -f "$apk" || ! -r "$apk" ]]; then
        record_fail "$label" "Check 1 (Existence & Size): APK missing or unreadable: $apk"
        return 1
    fi

    local size=""
    size="$(stat -c '%s' "$apk" 2>/dev/null || stat -f '%z' "$apk" 2>/dev/null || printf '')"
    if [[ ! "$size" =~ ^[0-9]+$ ]]; then
        record_fail "$label" "Check 1 (Existence & Size): unable to determine file size for $apk"
        return 0
    fi

    if (( size > MIN_APK_BYTES )); then
        record_pass "$label" "Check 1 (Existence & Size): readable regular file (${size} bytes > ${MIN_APK_BYTES})"
    else
        record_fail "$label" "Check 1 (Existence & Size): file size ${size} bytes <= ${MIN_APK_BYTES} byte minimum ($apk)"
    fi
    return 0
}

# ---------------------------------------------------------------------------
# Check 2: Signing Verification (apksigner verify --verbose --print-certs)
# ---------------------------------------------------------------------------
check_signing() {
    local label="$1"
    local apk="$2"
    local out_file="$TEMP_WORK_DIR/apksigner_${label}.txt"

    "$APKSIGNER" verify --verbose --print-certs "$apk" >"$out_file" 2>&1
    local rc=$?

    if (( rc != 0 )) || ! grep -Eq '^Verifies$' "$out_file"; then
        local first_err=""
        first_err="$(grep -m 1 -E '^(ERROR|DOES NOT VERIFY|Exception|com\.android\.apksig)' "$out_file" 2>/dev/null || head -n 1 "$out_file" 2>/dev/null || true)"
        record_fail "$label" "Check 2 (Signing): apksigner verification failed (exit=${rc}): ${first_err:-no output}"
        return
    fi

    local dns=()
    local line=""
    while IFS= read -r line; do
        if [[ "$line" =~ ^Signer\ #[0-9]+\ certificate\ DN:[[:space:]]*(.*)$ ]]; then
            local dn=""
            dn="$(trim_ws "${BASH_REMATCH[1]}")"
            if [[ -n "$dn" ]]; then
                dns+=("$dn")
            fi
        fi
    done < "$out_file"

    if (( ${#dns[@]} == 0 )); then
        record_fail "$label" "Check 2 (Signing): apksigner verified but no non-empty signer DN was reported"
        return
    fi

    if [[ "$label" == "release" ]]; then
        local dn=""
        for dn in "${dns[@]}"; do
            if printf '%s\n' "$dn" | grep -qiE '(^|,[[:space:]]*)CN[[:space:]]*=[[:space:]]*Android Debug([[:space:]]*,|$)'; then
                record_fail "$label" "Check 2 (Signing): release APK signed with forbidden debug certificate (DN: $dn)"
                return
            fi
        done
    fi

    record_pass "$label" "Check 2 (Signing): verified (signers=${#dns[@]}, DN: ${dns[0]})"
}

# ---------------------------------------------------------------------------
# Check 3: 4-Byte Zip Alignment (zipalign -c -v 4)
# ---------------------------------------------------------------------------
check_zipalign() {
    local label="$1"
    local apk="$2"
    local out_file="$TEMP_WORK_DIR/zipalign_${label}.txt"

    "$ZIPALIGN" -c -v 4 "$apk" >"$out_file" 2>&1
    local rc=$?

    if (( rc == 0 )); then
        record_pass "$label" "Check 3 (Zip Alignment): 4-byte alignment verified"
    else
        local bad_sample=""
        bad_sample="$(grep -m 3 'BAD' "$out_file" 2>/dev/null | tr '\n' '; ' || true)"
        if [[ -z "$bad_sample" ]]; then
            bad_sample="$(tail -n 2 "$out_file" 2>/dev/null | tr '\n' '; ' || true)"
        fi
        record_fail "$label" "Check 3 (Zip Alignment): zipalign failed (exit=${rc}): ${bad_sample:-unaligned}"
    fi
}

# ---------------------------------------------------------------------------
# Check 4: Badging Metadata (aapt2 dump badging)
# ---------------------------------------------------------------------------
check_badging() {
    local label="$1"
    local apk="$2"
    local out_file="$TEMP_WORK_DIR/badging_${label}.txt"
    local err_file="$TEMP_WORK_DIR/badging_${label}.err"

    "$AAPT2" dump badging "$apk" >"$out_file" 2>"$err_file"
    local rc=$?

    if (( rc != 0 )); then
        local err_line=""
        err_line="$(head -n 1 "$err_file" 2>/dev/null || true)"
        record_fail "$label" "Check 4 (Badging): aapt2 dump badging failed (exit=${rc}): ${err_line:-unknown error}"
        return
    fi

    local badging_errors=()

    if ! grep -Eq "^package: name='com\\.adveil\\.app'([[:space:]]|\$)" "$out_file"; then
        badging_errors+=("package name != '$EXPECTED_PACKAGE'")
    fi
    if ! grep -Eq "^(minSdkVersion|sdkVersion):'${EXPECTED_MIN_SDK}'\$" "$out_file"; then
        badging_errors+=("minSdkVersion/sdkVersion != '$EXPECTED_MIN_SDK'")
    fi
    if ! grep -Eq "^targetSdkVersion:'${EXPECTED_TARGET_SDK}'\$" "$out_file"; then
        badging_errors+=("targetSdkVersion != '$EXPECTED_TARGET_SDK'")
    fi
    if ! grep -Eq "^launchable-activity: name='com\\.adveil\\.app\\.ui\\.MainActivity'([[:space:]]|\$)" "$out_file"; then
        badging_errors+=("launchable-activity != '$EXPECTED_LAUNCHABLE_ACTIVITY'")
    fi
    if ! grep -Eq "^application-label:'${EXPECTED_APP_LABEL}'\$" "$out_file"; then
        badging_errors+=("application-label != '$EXPECTED_APP_LABEL'")
    fi

    if (( ${#badging_errors[@]} == 0 )); then
        record_pass "$label" "Check 4 (Badging): package=${EXPECTED_PACKAGE}, minSdk=${EXPECTED_MIN_SDK}, targetSdk=${EXPECTED_TARGET_SDK}, launcher=${EXPECTED_LAUNCHABLE_ACTIVITY}, label=${EXPECTED_APP_LABEL}"
    else
        local err=""
        for err in "${badging_errors[@]}"; do
            record_fail "$label" "Check 4 (Badging): $err"
        done
    fi
}

# ---------------------------------------------------------------------------
# Check 5: Scoped AndroidManifest.xml Tree, Resources & Permissions
# Sets global RESOLVED_CONFIG_PATH_<label> for Check 6.
# ---------------------------------------------------------------------------
RESOLVED_CONFIG_PATH=""

resolve_xml_resource_from_dump() {
    local res_dump_file="$1"
    local raw_id="$2"
    local tid=""
    tid="$(printf '%s' "${raw_id#@}" | tr '[:upper:]' '[:lower:]')"

    awk -v tid="$tid" '
        /^[[:space:]]*resource[[:space:]]+0x[0-9a-fA-F]+[[:space:]]+/ {
            if (in_res) {
                in_res = 0
            }
            if (tolower($2) == tid) {
                in_res = 1
                res_name = $3
            }
            next
        }
        in_res && /\(file\)/ && /type=XML/ {
            line = $0
            sub(/^.*\(file\)[[:space:]]+/, "", line)
            sub(/[[:space:]]+type=XML.*$/, "", line)
            print res_name "|" line
            exit 0
        }
    ' "$res_dump_file"
}

check_manifest_and_permissions() {
    local label="$1"
    local apk="$2"
    RESOLVED_CONFIG_PATH=""

    local tree_file="$TEMP_WORK_DIR/manifest_tree_${label}.txt"
    local tree_err="$TEMP_WORK_DIR/manifest_tree_${label}.err"
    local parsed_file="$TEMP_WORK_DIR/manifest_parsed_${label}.txt"
    local res_file="$TEMP_WORK_DIR/resources_${label}.txt"
    local res_err="$TEMP_WORK_DIR/resources_${label}.err"
    local perms_file="$TEMP_WORK_DIR/permissions_${label}.txt"
    local perms_err="$TEMP_WORK_DIR/permissions_${label}.err"

    "$AAPT2" dump xmltree "$apk" --file AndroidManifest.xml >"$tree_file" 2>"$tree_err"
    local rc=$?
    if (( rc != 0 )); then
        local err_line=""
        err_line="$(head -n 1 "$tree_err" 2>/dev/null || true)"
        record_fail "$label" "Check 5 (Manifest Tree): aapt2 dump xmltree AndroidManifest.xml failed (exit=${rc}): ${err_line:-unknown error}"
        return
    fi

    # Indentation-stack tree parser scoped strictly to exact XML element paths
    awk -v expected_svc="$EXPECTED_SERVICE_CLASS" -v default_pkg="$EXPECTED_PACKAGE" '
        function lead_spaces(s) {
            match(s, /^[ ]*/)
            return RLENGTH
        }
        function current_path(    i, p) {
            p = ""
            for (i = 1; i <= sp; i++) {
                p = (i == 1 ? tag[i] : p "/" tag[i])
            }
            return p
        }
        function normalize_class(pkg, name) {
            if (name == "") return ""
            if (substr(name, 1, 1) == ".") return pkg name
            if (index(name, ".") == 0) return pkg "." name
            return name
        }
        function parse_attr(line, out,    eq_pos, lhs, rhs) {
            sub(/^[ ]*A:[ ]+/, "", line)
            eq_pos = index(line, "=")
            if (eq_pos == 0) return 0
            lhs = substr(line, 1, eq_pos - 1)
            rhs = substr(line, eq_pos + 1)
            sub(/\(0x[0-9a-fA-F]+\)$/, "", lhs)
            if (lhs ~ /^http:\/\/schemas\.android\.com\/apk\/res\/android:/) {
                sub(/^http:\/\/schemas\.android\.com\/apk\/res\/android:/, "", lhs)
                out["ns"] = "android"
            } else if (lhs ~ /^android:/) {
                sub(/^android:/, "", lhs)
                out["ns"] = "android"
            } else {
                out["ns"] = ""
            }
            out["key"] = lhs
            if (rhs ~ /^"/) {
                sub(/[ ]+\(Raw: ".*"\)$/, "", rhs)
                if (rhs ~ /^".*"$/) {
                    rhs = substr(rhs, 2, length(rhs) - 2)
                }
            }
            out["val"] = rhs
            return 1
        }
        function on_open(path) {
            if (path == "manifest/application/service") {
                svc_name = ""; svc_perm = ""; svc_exported = ""
                svc_has_action = 0; svc_meta_res = ""
            } else if (path == "manifest/application/service/meta-data") {
                md_name = ""; md_res = ""
            } else if (path == "manifest/application/activity") {
                act_name = ""
            } else if (path == "manifest/queries/intent") {
                q_has_main = 0; q_has_launcher = 0
            }
        }
        function on_close(path,    pkg, norm) {
            pkg = (manifest_pkg != "" ? manifest_pkg : default_pkg)
            if (path == "manifest/application/service/meta-data") {
                if (md_name == "android.accessibilityservice") {
                    svc_meta_res = md_res
                }
            } else if (path == "manifest/application/service") {
                norm = normalize_class(pkg, svc_name)
                if (norm == expected_svc) {
                    target_svc_found = 1
                    target_svc_perm = svc_perm
                    target_svc_exported = svc_exported
                    target_svc_action = svc_has_action
                    target_svc_meta_res = svc_meta_res
                }
            } else if (path == "manifest/application/activity") {
                norm = normalize_class(pkg, act_name)
                if (norm != "") {
                    activities[norm] = 1
                }
            } else if (path == "manifest/queries/intent") {
                if (q_has_main && q_has_launcher) {
                    queries_ok = 1
                }
            }
        }
        BEGIN {
            sp = 0
            manifest_pkg = ""
            target_svc_found = 0
            target_svc_perm = ""
            target_svc_exported = ""
            target_svc_action = 0
            target_svc_meta_res = ""
            queries_ok = 0
        }
        /^[ ]*E:[ ]+/ {
            ind = lead_spaces($0)
            while (sp > 0 && eind[sp] >= ind) {
                on_close(current_path())
                sp--
            }
            elem = $0
            sub(/^[ ]*E:[ ]+/, "", elem)
            sub(/[[:space:]].*$/, "", elem)
            sp++
            tag[sp] = elem
            eind[sp] = ind
            on_open(current_path())
            next
        }
        /^[ ]*A:[ ]+/ {
            if (sp == 0) next
            if (!parse_attr($0, a)) next
            p = current_path()
            if (p == "manifest" && a["ns"] == "" && a["key"] == "package") {
                manifest_pkg = a["val"]
            } else if (p == "manifest/application/service" && a["ns"] == "android") {
                if (a["key"] == "name") svc_name = a["val"]
                else if (a["key"] == "permission") svc_perm = a["val"]
                else if (a["key"] == "exported") svc_exported = a["val"]
            } else if (p == "manifest/application/service/intent-filter/action" && a["ns"] == "android" && a["key"] == "name") {
                if (a["val"] == "android.accessibilityservice.AccessibilityService") {
                    svc_has_action = 1
                }
            } else if (p == "manifest/application/service/meta-data" && a["ns"] == "android") {
                if (a["key"] == "name") md_name = a["val"]
                else if (a["key"] == "resource") md_res = a["val"]
            } else if (p == "manifest/application/activity" && a["ns"] == "android" && a["key"] == "name") {
                act_name = a["val"]
            } else if (p == "manifest/queries/intent/action" && a["ns"] == "android" && a["key"] == "name") {
                if (a["val"] == "android.intent.action.MAIN") q_has_main = 1
            } else if (p == "manifest/queries/intent/category" && a["ns"] == "android" && a["key"] == "name") {
                if (a["val"] == "android.intent.category.LAUNCHER") q_has_launcher = 1
            } else if ((p == "manifest/uses-permission" || p == "manifest/uses-permission-sdk-23" || p == "manifest/uses-permission-sdk-m") && a["ns"] == "android" && a["key"] == "name") {
                if (a["val"] != "") manifest_perms[a["val"]] = 1
            }
            next
        }
        END {
            while (sp > 0) {
                on_close(current_path())
                sp--
            }
            printf "MANIFEST_PKG=%s\n", manifest_pkg
            printf "SVC_FOUND=%d\n", target_svc_found
            printf "SVC_PERM=%s\n", target_svc_perm
            printf "SVC_EXPORTED=%s\n", target_svc_exported
            printf "SVC_HAS_ACTION=%d\n", target_svc_action
            printf "SVC_META_RES=%s\n", target_svc_meta_res
            printf "QUERIES_OK=%d\n", queries_ok
            for (act in activities) {
                printf "ACTIVITY=%s\n", act
            }
            for (pm in manifest_perms) {
                printf "MANIFEST_PERM=%s\n", pm
            }
        }
    ' "$tree_file" >"$parsed_file"

    local svc_found="0" svc_perm="" svc_exported="" svc_has_action="0" svc_meta_res="" queries_ok="0"
    local found_activities=()
    local found_manifest_perms=()
    local line=""

    while IFS= read -r line; do
        case "$line" in
            SVC_FOUND=*) svc_found="${line#SVC_FOUND=}" ;;
            SVC_PERM=*) svc_perm="${line#SVC_PERM=}" ;;
            SVC_EXPORTED=*) svc_exported="${line#SVC_EXPORTED=}" ;;
            SVC_HAS_ACTION=*) svc_has_action="${line#SVC_HAS_ACTION=}" ;;
            SVC_META_RES=*) svc_meta_res="${line#SVC_META_RES=}" ;;
            QUERIES_OK=*) queries_ok="${line#QUERIES_OK=}" ;;
            ACTIVITY=*) found_activities+=("${line#ACTIVITY=}") ;;
            MANIFEST_PERM=*) found_manifest_perms+=("${line#MANIFEST_PERM=}") ;;
        esac
    done < "$parsed_file"

    # --- Check 5a: AdVeilAccessibilityService declaration & config resource ---
    local svc_errors=()
    if [[ "$svc_found" != "1" ]]; then
        svc_errors+=("missing <service android:name=\"$EXPECTED_SERVICE_CLASS\">")
    else
        if [[ "$svc_perm" != "$EXPECTED_SERVICE_PERMISSION" ]]; then
            svc_errors+=("service android:permission='${svc_perm:-<missing>}' (expected '$EXPECTED_SERVICE_PERMISSION')")
        fi
        if ! is_xml_bool_true "$svc_exported"; then
            svc_errors+=("service android:exported='${svc_exported:-<missing>}' (expected true)")
        fi
        if [[ "$svc_has_action" != "1" ]]; then
            svc_errors+=("service missing <intent-filter><action android:name=\"$EXPECTED_SERVICE_ACTION\"/>")
        fi
        if [[ "$svc_meta_res" =~ ^@0x[0-9a-fA-F]+$ ]]; then
            "$AAPT2" dump resources "$apk" >"$res_file" 2>"$res_err"
            local res_rc=$?
            if (( res_rc != 0 )); then
                svc_errors+=("aapt2 dump resources failed (exit=${res_rc}) while resolving $svc_meta_res")
            else
                local resolved=""
                resolved="$(resolve_xml_resource_from_dump "$res_file" "$svc_meta_res")"
                if [[ -z "$resolved" ]]; then
                    svc_errors+=("service <meta-data> resource $svc_meta_res did not resolve to an XML file in resources.arsc")
                else
                    local res_name="${resolved%%|*}"
                    local res_path="${resolved#*|}"
                    if [[ "$res_name" != "$EXPECTED_CONFIG_RES_NAME" ]]; then
                        svc_errors+=("service <meta-data> resource $svc_meta_res resolved to '$res_name' (expected '$EXPECTED_CONFIG_RES_NAME')")
                    fi
                    if [[ -z "$res_path" ]]; then
                        svc_errors+=("service <meta-data> resource $svc_meta_res has empty packaged XML path")
                    else
                        RESOLVED_CONFIG_PATH="$res_path"
                    fi
                fi
            fi
        elif [[ "$svc_meta_res" == "@${EXPECTED_CONFIG_RES_NAME}" ]]; then
            RESOLVED_CONFIG_PATH="$FALLBACK_CONFIG_PATH"
        else
            svc_errors+=("service missing <meta-data android:name=\"$EXPECTED_SERVICE_META_NAME\" android:resource=\"@0x...\"/> (got '${svc_meta_res:-<missing>}')")
        fi
    fi

    if (( ${#svc_errors[@]} == 0 )); then
        record_pass "$label" "Check 5a (Manifest Service): $EXPECTED_SERVICE_CLASS verified (exported=true, BIND_ACCESSIBILITY_SERVICE, config=${RESOLVED_CONFIG_PATH})"
    else
        local e=""
        for e in "${svc_errors[@]}"; do
            record_fail "$label" "Check 5a (Manifest Service): $e"
        done
    fi

    # --- Check 5b: All 5 Required Activities ---
    local missing_acts=()
    local req_act="" act="" found=0
    for req_act in "${REQUIRED_ACTIVITIES[@]}"; do
        found=0
        for act in "${found_activities[@]}"; do
            if [[ "$act" == "$req_act" ]]; then
                found=1
                break
            fi
        done
        if (( found == 0 )); then
            missing_acts+=("$req_act")
        fi
    done

    if (( ${#missing_acts[@]} == 0 )); then
        record_pass "$label" "Check 5b (Manifest Activities): all 5 required Activities registered"
    else
        local ma=""
        for ma in "${missing_acts[@]}"; do
            record_fail "$label" "Check 5b (Manifest Activities): missing activity '$ma'"
        done
    fi

    # --- Check 5c: <queries><intent> ACTION_MAIN + CATEGORY_LAUNCHER ---
    if [[ "$queries_ok" == "1" ]]; then
        record_pass "$label" "Check 5c (Manifest Queries): <queries><intent> declares ACTION_MAIN + CATEGORY_LAUNCHER"
    else
        record_fail "$label" "Check 5c (Manifest Queries): missing <queries><intent> containing both android.intent.action.MAIN and android.intent.category.LAUNCHER"
    fi

    # --- Check 5d: Zero Forbidden Permissions (Manifest Tree + aapt2 dump permissions) ---
    "$AAPT2" dump permissions "$apk" >"$perms_file" 2>"$perms_err"
    local perms_rc=$?
    local forbidden_hits=()
    local fp="" mp=""

    if (( perms_rc != 0 )); then
        record_fail "$label" "Check 5d (Permissions): aapt2 dump permissions failed (exit=${perms_rc})"
    else
        for fp in "${FORBIDDEN_PERMISSIONS[@]}"; do
            local hit=0
            for mp in "${found_manifest_perms[@]}"; do
                if [[ "$mp" == "$fp" ]]; then
                    hit=1
                    break
                fi
            done
            if (( hit == 0 )) && grep -Eq "name='${fp//./\\.}'([[:space:]]|\$)" "$perms_file"; then
                hit=1
            fi
            if (( hit == 1 )); then
                forbidden_hits+=("$fp")
            fi
        done

        if (( ${#forbidden_hits[@]} == 0 )); then
            record_pass "$label" "Check 5d (Permissions): zero forbidden permissions (INTERNET, QUERY_ALL_PACKAGES, SYSTEM_ALERT_WINDOW, RECORD_AUDIO absent)"
        else
            local fh=""
            for fh in "${forbidden_hits[@]}"; do
                record_fail "$label" "Check 5d (Permissions): forbidden permission declared: $fh"
            done
        fi
    fi
}

# ---------------------------------------------------------------------------
# Check 6: Accessibility Config XML (canRetrieveWindowContent & canPerformGestures)
# ---------------------------------------------------------------------------
check_accessibility_config_xml() {
    local label="$1"
    local apk="$2"
    local config_path="$3"

    if [[ -z "$config_path" ]]; then
        config_path="$FALLBACK_CONFIG_PATH"
    fi

    local cfg_tree="$TEMP_WORK_DIR/acc_cfg_${label}.txt"
    local cfg_err="$TEMP_WORK_DIR/acc_cfg_${label}.err"
    local cfg_parsed="$TEMP_WORK_DIR/acc_cfg_parsed_${label}.txt"

    "$AAPT2" dump xmltree "$apk" --file "$config_path" >"$cfg_tree" 2>"$cfg_err"
    local rc=$?
    if (( rc != 0 )); then
        local err_line=""
        err_line="$(head -n 1 "$cfg_err" 2>/dev/null || true)"
        record_fail "$label" "Check 6 (Accessibility Config XML): failed to dump '$config_path' (exit=${rc}): ${err_line:-not found}"
        return
    fi

    awk '
        function lead_spaces(s) {
            match(s, /^[ ]*/)
            return RLENGTH
        }
        function current_path(    i, p) {
            p = ""
            for (i = 1; i <= sp; i++) {
                p = (i == 1 ? tag[i] : p "/" tag[i])
            }
            return p
        }
        function parse_attr(line, out,    eq_pos, lhs, rhs) {
            sub(/^[ ]*A:[ ]+/, "", line)
            eq_pos = index(line, "=")
            if (eq_pos == 0) return 0
            lhs = substr(line, 1, eq_pos - 1)
            rhs = substr(line, eq_pos + 1)
            sub(/\(0x[0-9a-fA-F]+\)$/, "", lhs)
            if (lhs ~ /^http:\/\/schemas\.android\.com\/apk\/res\/android:/) {
                sub(/^http:\/\/schemas\.android\.com\/apk\/res\/android:/, "", lhs)
                out["ns"] = "android"
            } else if (lhs ~ /^android:/) {
                sub(/^android:/, "", lhs)
                out["ns"] = "android"
            } else {
                out["ns"] = ""
            }
            out["key"] = lhs
            out["val"] = rhs
            return 1
        }
        BEGIN {
            sp = 0
            root_found = 0
            can_retrieve = ""
            can_gestures = ""
        }
        /^[ ]*E:[ ]+/ {
            ind = lead_spaces($0)
            while (sp > 0 && eind[sp] >= ind) {
                sp--
            }
            elem = $0
            sub(/^[ ]*E:[ ]+/, "", elem)
            sub(/[[:space:]].*$/, "", elem)
            sp++
            tag[sp] = elem
            eind[sp] = ind
            if (current_path() == "accessibility-service") {
                root_found = 1
            }
            next
        }
        /^[ ]*A:[ ]+/ {
            if (sp == 0) next
            if (current_path() != "accessibility-service") next
            if (!parse_attr($0, a)) next
            if (a["ns"] == "android" && a["key"] == "canRetrieveWindowContent") {
                can_retrieve = a["val"]
            } else if (a["ns"] == "android" && a["key"] == "canPerformGestures") {
                can_gestures = a["val"]
            }
            next
        }
        END {
            printf "ROOT_FOUND=%d\n", root_found
            printf "CAN_RETRIEVE=%s\n", can_retrieve
            printf "CAN_GESTURES=%s\n", can_gestures
        }
    ' "$cfg_tree" >"$cfg_parsed"

    local root_found="0" can_retrieve="" can_gestures="" line=""
    while IFS= read -r line; do
        case "$line" in
            ROOT_FOUND=*) root_found="${line#ROOT_FOUND=}" ;;
            CAN_RETRIEVE=*) can_retrieve="${line#CAN_RETRIEVE=}" ;;
            CAN_GESTURES=*) can_gestures="${line#CAN_GESTURES=}" ;;
        esac
    done < "$cfg_parsed"

    local cfg_errors=()
    if [[ "$root_found" != "1" ]]; then
        cfg_errors+=("missing <accessibility-service> root element in '$config_path'")
    else
        if ! is_xml_bool_true "$can_retrieve"; then
            cfg_errors+=("canRetrieveWindowContent='${can_retrieve:-<missing>}' (expected true) in '$config_path'")
        fi
        if ! is_xml_bool_true "$can_gestures"; then
            cfg_errors+=("canPerformGestures='${can_gestures:-<missing>}' (expected true) in '$config_path'")
        fi
    fi

    if (( ${#cfg_errors[@]} == 0 )); then
        record_pass "$label" "Check 6 (Accessibility Config XML): '$config_path' has canRetrieveWindowContent=true and canPerformGestures=true"
    else
        local e=""
        for e in "${cfg_errors[@]}"; do
            record_fail "$label" "Check 6 (Accessibility Config XML): $e"
        done
    fi
}

# ---------------------------------------------------------------------------
# Check 7: R8 Multi-DEX Class Survival (dexdump -f on Release APK)
# ---------------------------------------------------------------------------
check_release_r8_classes() {
    local apk="$1"
    local dex_dir="$TEMP_WORK_DIR/release_dex"
    local classes_file="$TEMP_WORK_DIR/release_classes.txt"
    local dex_err="$TEMP_WORK_DIR/release_dexdump.err"
    local dex_count=0
    local dex_rc=0

    mkdir -p "$dex_dir"

    if command -v unzip >/dev/null 2>&1; then
        unzip -j -q "$apk" 'classes*.dex' -d "$dex_dir" >/dev/null 2>&1 || true
        local dex_files=()
        shopt -s nullglob
        dex_files=("$dex_dir"/classes*.dex)
        shopt -u nullglob

        dex_count="${#dex_files[@]}"
        if (( dex_count == 0 )); then
            record_fail "release" "Check 7 (R8 Class Survival): no classes*.dex entries found in $apk"
            return
        fi

        "$DEXDUMP" -f "${dex_files[@]}" 2>"$dex_err" \
            | grep -E '^[[:space:]]*Class descriptor[[:space:]]*:' >"$classes_file"
        local pipe_rc=("${PIPESTATUS[@]}")
        dex_rc="${pipe_rc[0]}"
    else
        "$DEXDUMP" -f "$apk" 2>"$dex_err" \
            | grep -E '^[[:space:]]*Class descriptor[[:space:]]*:' >"$classes_file"
        local pipe_rc=("${PIPESTATUS[@]}")
        dex_rc="${pipe_rc[0]}"
        dex_count=1
    fi

    if (( dex_rc != 0 )); then
        local err_line=""
        err_line="$(head -n 1 "$dex_err" 2>/dev/null || true)"
        record_fail "release" "Check 7 (R8 Class Survival): dexdump failed (exit=${dex_rc}): ${err_line:-unknown error}"
        return
    fi

    if [[ ! -s "$classes_file" ]]; then
        record_fail "release" "Check 7 (R8 Class Survival): dexdump extracted zero class descriptors from $apk"
        return
    fi

    local missing_classes=()
    local desc=""
    for desc in "${REQUIRED_RELEASE_DEX_DESCRIPTORS[@]}"; do
        if ! grep -Fq "'${desc}'" "$classes_file"; then
            missing_classes+=("$desc")
        fi
    done

    if (( ${#missing_classes[@]} == 0 )); then
        record_pass "release" "Check 7 (R8 Class Survival): all ${#REQUIRED_RELEASE_DEX_DESCRIPTORS[@]} core component classes preserved across ${dex_count} DEX file(s)"
    else
        local mc=""
        for mc in "${missing_classes[@]}"; do
            record_fail "release" "Check 7 (R8 Class Survival): missing DEX class descriptor '${mc}'"
        done
    fi
}

# ---------------------------------------------------------------------------
# Audit Driver
# ---------------------------------------------------------------------------
audit_apk() {
    local label="$1"
    local apk="$2"

    printf '\n=== Auditing %s APK: %s ===\n' "$label" "$apk"

    if ! check_existence_and_size "$label" "$apk"; then
        return 1
    fi

    check_signing "$label" "$apk"
    check_zipalign "$label" "$apk"
    check_badging "$label" "$apk"
    check_manifest_and_permissions "$label" "$apk"
    check_accessibility_config_xml "$label" "$apk" "$RESOLVED_CONFIG_PATH"
    return 0
}

printf 'AdVeil Opaque-Box APK Verification Harness\n'
printf '  Build-Tools : %s\n' "$BUILD_TOOLS_DIR"
printf '  Debug APK   : %s\n' "$DEBUG_APK"
printf '  Release APK : %s\n' "$RELEASE_APK"

audit_apk "debug" "$DEBUG_APK" || true

if audit_apk "release" "$RELEASE_APK"; then
    check_release_r8_classes "$RELEASE_APK"
fi

# ---------------------------------------------------------------------------
# Check 8: Structured Summary & Final Exit Code
# ---------------------------------------------------------------------------
printf '\n============================================================\n'
printf 'AdVeil APK Verification Summary\n'
printf '============================================================\n'
printf '  Build-Tools : %s\n' "$BUILD_TOOLS_DIR"
printf '  Debug APK   : %s\n' "$DEBUG_APK"
printf '  Release APK : %s\n' "$RELEASE_APK"
printf '  Passed      : %d\n' "$PASS_COUNT"
printf '  Failed      : %d\n' "$FAIL_COUNT"

if (( FAIL_COUNT > 0 )); then
    printf '  Failures    :\n'
    for f in "${FAILURES[@]}"; do
        printf '    - %s\n' "$f"
    done
    printf '  Result      : FAIL\n'
    printf '============================================================\n'
    exit 1
fi

if (( PASS_COUNT == 0 )); then
    printf '  Result      : FAIL (no checks executed)\n'
    printf '============================================================\n'
    exit 1
fi

printf '  Result      : PASS\n'
printf '============================================================\n'
exit 0
