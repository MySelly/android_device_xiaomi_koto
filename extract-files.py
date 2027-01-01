#!/usr/bin/env -S PYTHONPATH=../../../tools/extract-utils python3
#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

from extract_utils.fixups_blob import blob_fixup, blob_fixups_user_type
from extract_utils.fixups_lib import (
    lib_fixups,
    lib_fixups_user_type,
)
from extract_utils.main import ExtractUtils, ExtractUtilsModule

namespace_imports = [
    'device/xiaomi/koto',
    'hardware/mediatek',
    'hardware/mediatek/libmtkperf_client',
]


# These exist in the source tree too, but only for /system (or in an unusable
# form), so the blobs carry MODULE_SUFFIX=_vendor in proprietary-files.txt.
def lib_fixup_vendor_suffix(lib: str, partition: str, *args, **kwargs):
    return f'{lib}_vendor' if partition == 'vendor' else None


lib_fixups: lib_fixups_user_type = {
    **lib_fixups,
    (
        'android.hardware.soundtrigger3-impl',
        'libOpenCL',
        'libbt-vendor',
        'libformatter',
        'libion_mtk',
        'sound_trigger.primary.default',
        'vendor.mediatek.hardware.videotelephony-V1-ndk',
    ): lib_fixup_vendor_suffix,
}

# The stock vendor image mixes several versions of the same AIDL interface.
# Soong allows only one version per dependency tree, so the blobs are moved to
# the version the source libraries use. Frozen AIDL versions are add-only, and
# every symbol these blobs import has the same size in both versions.
AIDL = 'android.hardware.'


def aidl_fixup(*bumps: tuple[str, str, str]) -> blob_fixup:
    fixup = blob_fixup()
    for name, old, new in bumps:
        fixup = fixup.replace_needed(
            f'{AIDL}{name}-V{old}-ndk.so',
            f'{AIDL}{name}-V{new}-ndk.so',
        )
    return fixup


# hardware/mediatek builds these interface libraries itself, under the same file
# names. The stock copies are installed as <name>-mt6789.so for the blobs.
def private_fixup(fixup: blob_fixup, *names: str) -> blob_fixup:
    for name in names:
        fixup = fixup.replace_needed(f'{name}.so', f'{name}-mt6789.so')
    return fixup


# The blobs keep tinyxml2::XMLDocument on the stack or inside their own objects,
# and the class has grown since they were built (0x308 -> 0x370 bytes), so the
# source libtinyxml2 writes past its end. libtinyxml2-v36 has the old layout.
blob_fixups: blob_fixups_user_type = {
    # Its name is too common for a module
    'system_ext/lib64/libimsma.so': blob_fixup()
        .replace_needed('libsink.so', 'libsink-mtk.so'),
    'system_ext/lib64/libsink-mtk.so': blob_fixup()
        .fix_soname()
        .add_needed('libaudioclient_shim.so'),
    'system_ext/priv-app/ImsService/ImsService.apk': blob_fixup()
        .apktool_patch('blob-patches/ImsService'),
    'system_ext/priv-app/MtkTelephonyAssist/MtkTelephonyAssist.apk': blob_fixup()
        .apktool_patch('blob-patches/MtkTelephonyAssist'),
    # Android sends its touch and blur hints as INTERACTION and
    # EXPENSIVE_RENDERING, and the stock table has neither. Raise the clocks on a
    # touch, also for SystemUI, which is in the foreground group and not in
    # top-app while the shade starts to move. Keep the GPU up while there is blur.
    'vendor/etc/powerscntbl.xml': blob_fixup()
        .regex_replace(
            r'(    <scenario powerhint="MTKPOWER_HINT_APP_TOUCH">\n)',
            '    <scenario powerhint="INTERACTION">\n'
            '        <data cmd="PERF_RES_CPUFREQ_MIN_CLUSTER_0" param1="1800000"></data>\n'
            '        <data cmd="PERF_RES_CPUFREQ_MIN_CLUSTER_1" param1="2000000"></data>\n'
            '        <data cmd="PERF_RES_CPUFREQ_CCI_FREQ" param1="1"></data>\n'
            '        <data cmd="PERF_RES_DRAM_OPP_MIN" param1="0"></data>\n'
            '        <data cmd="PERF_RES_GPU_FREQ_MIN" param1="0"></data>\n'
            '        <data cmd="PERF_RES_SCHED_UCLAMP_MIN_FG" param1="100"></data>\n'
            '        <data cmd="PERF_RES_SCHED_UCLAMP_MIN_TA" param1="100"></data>\n'
            '    </scenario>\n'
            '    <scenario powerhint="EXPENSIVE_RENDERING">\n'
            '        <data cmd="PERF_RES_GPU_FREQ_MIN" param1="0"></data>\n'
            '    </scenario>\n'
            r'\1',
        ),
    # hardware/mediatek builds services with the stock file names
    'vendor/etc/init/memtrack-koto.rc': blob_fixup()
        .regex_replace('memtrack-service.mediatek', 'memtrack-service.koto'),
    'vendor/etc/init/thermal-mediatek.rc': blob_fixup()
        .regex_replace('thermal-service.mediatek', 'thermal-service.koto'),
    # external/libmnl is an unrelated netlink library with the same name
    'vendor/lib64/libmnl-mt6789.so': blob_fixup()
        .fix_soname(),
    # libsensorndkbridge brings V3, two versions in one binary are not allowed
    'vendor/bin/mnld': aidl_fixup(('sensors', '2', '3'))
        .replace_needed('libmnl.so', 'libmnl-mt6789.so'),
    # Uses RefBase without linking to it
    'vendor/lib64/libmorpho_video_stabilizer.so': blob_fixup()
        .add_needed('libutils.so'),
    'vendor/lib64/libnir_neon_driver_ndk.mtk.vndk.so': blob_fixup()
        .fix_soname(),
    'vendor/lib64/libspeech_enh_lib.so': blob_fixup()
        .fix_soname(),
    # The libnativewindow that vendor modules are checked against has no versions
    'vendor/lib64/libMiVideoFilter.so': blob_fixup()
        .clear_symbol_version('AHardwareBuffer_allocate')
        .clear_symbol_version('AHardwareBuffer_describe')
        .clear_symbol_version('AHardwareBuffer_lockPlanes')
        .clear_symbol_version('AHardwareBuffer_release')
        .clear_symbol_version('AHardwareBuffer_unlock'),
    'vendor/lib64/libTrueSight.so': blob_fixup()
        .clear_symbol_version('AHardwareBuffer_allocate')
        .clear_symbol_version('AHardwareBuffer_describe')
        .clear_symbol_version('AHardwareBuffer_lock')
        .clear_symbol_version('AHardwareBuffer_lockPlanes')
        .clear_symbol_version('AHardwareBuffer_release')
        .clear_symbol_version('AHardwareBuffer_unlock'),
    'vendor/lib64/libtflite_mtk.so': blob_fixup()
        .clear_symbol_version('AHardwareBuffer_allocate')
        .clear_symbol_version('AHardwareBuffer_lock')
        .clear_symbol_version('AHardwareBuffer_release')
        .clear_symbol_version('AHardwareBuffer_unlock'),
    'vendor/lib64/mt6789/libneuron_adapter_mgvi.so': blob_fixup()
        .clear_symbol_version('AHardwareBuffer_describe')
        .clear_symbol_version('AHardwareBuffer_lock')
        .clear_symbol_version('AHardwareBuffer_unlock'),
    # hardware/mediatek installs an empty stub as libperfctl_vendor.so. Its
    # xgfGetFPS() returns at once where the stock one waits, and this library
    # calls it in a loop, so point it to the stock copy.
    'vendor/lib64/lib_power_applist.so': blob_fixup()
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v36.so')
        .binary_regex_replace(b'libperfctl_vendor\\.so', b'libperfctl_mt6789.so'),
    (
        'vendor/bin/hw/android.hardware.audio.service-aidl.mediatek',
        'vendor/lib64/hw/android.hardware.soundtrigger3-impl.so',
        'vendor/lib64/soundfx/libaecsw_mtk.so',
        'vendor/lib64/soundfx/libagc1sw_mtk.so',
        'vendor/lib64/soundfx/libagc2sw_mtk.so',
        'vendor/lib64/soundfx/libbassboostsw-mt6789.so',
        'vendor/lib64/soundfx/libbundleaidl-mt6789.so',
        'vendor/lib64/soundfx/libdlbvolaidl.so',
        'vendor/lib64/soundfx/libdownmixaidl-mt6789.so',
        'vendor/lib64/soundfx/libdynamicsprocessingaidl-mt6789.so',
        'vendor/lib64/soundfx/libenvreverbsw-mt6789.so',
        'vendor/lib64/soundfx/libequalizersw-mt6789.so',
        'vendor/lib64/soundfx/libextensioneffect-mt6789.so',
        'vendor/lib64/soundfx/libhapticgeneratoraidl-mt6789.so',
        'vendor/lib64/soundfx/libloudnessenhanceraidl-mt6789.so',
        'vendor/lib64/soundfx/libmisoundfx_aidl.so',
        'vendor/lib64/soundfx/libnssw_mtk.so',
        'vendor/lib64/soundfx/libpreprocessingaidl_mtk.so',
        'vendor/lib64/soundfx/libpresetreverbsw-mt6789.so',
        'vendor/lib64/soundfx/libreverbaidl-mt6789.so',
        'vendor/lib64/soundfx/libspatializeraidl.so',
        'vendor/lib64/soundfx/libswdapaidl.so',
        'vendor/lib64/soundfx/libswgamedapaidl.so',
        'vendor/lib64/soundfx/libswspatializeraidl.so',
        'vendor/lib64/soundfx/libvirtualizersw-mt6789.so',
        'vendor/lib64/soundfx/libvisualizeraidl-mt6789.so',
        'vendor/lib64/soundfx/libvolumesw-mt6789.so',
    ): private_fixup(blob_fixup(), 'libaudio_aidl_conversion_common_ndk'),
    'vendor/lib64/android.hardware.audio.core-impl-mediatek.so': private_fixup(blob_fixup(), 'libaudio_aidl_conversion_common_ndk')
        .add_needed('libaudioutils_shim.so'),
    'vendor/lib64/libbluetooth_audio_session_aidl_mtk.so': private_fixup(blob_fixup(), 'vendor.mediatek.hardware.bluetooth.audio-V1-ndk'),
    'vendor/lib64/hw/vendor.mediatek.hardware.bluetooth.audio@2.1-impl.so': private_fixup(blob_fixup(), 'vendor.mediatek.hardware.bluetooth.audio-V1-ndk', 'vendor.mediatek.hardware.bluetooth.audio@2.1'),
    (
        'vendor/lib64/android.hardware.bluetooth.audio-impl-mediatek.so',
        'vendor/lib64/hw/vendor.mediatek.hardware.bluetooth.audio@2.2-impl.so',
    ): private_fixup(blob_fixup(), 'vendor.mediatek.hardware.bluetooth.audio-V1-ndk', 'vendor.mediatek.hardware.bluetooth.audio@2.1', 'vendor.mediatek.hardware.bluetooth.audio@2.2'),
    'vendor/lib64/vendor.mediatek.hardware.bluetooth.audio@2.2-mt6789.so': private_fixup(blob_fixup(), 'vendor.mediatek.hardware.bluetooth.audio@2.1'),
    'vendor/lib64/libbluetooth_audio_session_mediatek.so': private_fixup(blob_fixup(), 'vendor.mediatek.hardware.bluetooth.audio@2.1', 'vendor.mediatek.hardware.bluetooth.audio@2.2'),
    (
        'vendor/lib64/libmtk-ril.so',
        'vendor/lib64/libmtkmipc-ril.so',
    ): private_fixup(blob_fixup(), 'vendor.mediatek.hardware.netdagent@1.0'),
    'vendor/lib64/mt6789/libcam.hal3a.v3.platform.so': private_fixup(blob_fixup(), 'vendor.mediatek.hardware.mtkpower-V1-ndk'),
    'vendor/lib64/android.hardware.power-service-mediatek.so': private_fixup(blob_fixup(), 'vendor.mediatek.hardware.mtkpower-V2-ndk')
        # Hold the touch boost for 700 ms instead of 80 (mov w8, #80)
        .binary_regex_replace(b'\x08\x0a\x80\x52', b'\x88\x57\x80\x52')
        # setMode() knows LAUNCH (5), but not EXPENSIVE_RENDERING (6), whose hint
        # is the next one (b.ne, mov w21, #913 -> b.lt, add w21, w21, #908)
        .binary_regex_replace(
            b'\xbf\x16\x00\x71\x41\x0a\x00\x54\x35\x72\x80\x52',
            b'\xbf\x16\x00\x71\x4b\x0a\x00\x54\xb5\x32\x0e\x11',
        ),
    (
        'vendor/lib64/libpqxmlflagparser.so',
        'vendor/lib64/libpqxmlparser.so',
        'vendor/lib64/libsilkybrightnesscore.so',
    ): blob_fixup()
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v36.so'),
    'vendor/lib64/hw/android.hardware.audio.effect.aidl-impl-mediatek.so': private_fixup(blob_fixup()
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v36.so'), 'libaudio_aidl_conversion_common_ndk'),
    'vendor/lib64/hw/audio.primary.mediatek.so': private_fixup(aidl_fixup(('audio.effect', '2', '3'), ('bluetooth.audio', '4', '5'))
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v36.so'), 'vendor.mediatek.hardware.bluetooth.audio-V1-ndk'),
    'vendor/lib64/libpowerhal.so': private_fixup(aidl_fixup(('bluetooth.audio', '4', '5'))
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v36.so'), 'vendor.mediatek.hardware.bluetooth.audio@2.1', 'vendor.mediatek.hardware.bluetooth.audio@2.2', 'vendor.mediatek.hardware.netdagent@1.0'),
    'vendor/lib64/mt6789/libmtkcam_hal_aidl_common.so': aidl_fixup(('camera.common', '2', '1')),
    'vendor/lib64/mt6789/libmtkcam_grallocutils.so': aidl_fixup(('graphics.common', '5', '7')),
    (
        'vendor/bin/hw/mt6789/android.hardware.graphics.allocator-V2-service-mediatek.mt6789',
        'vendor/lib/hw/mt6789/mapper.mediatek.so',
        'vendor/lib/libgpud.so',
        'vendor/lib/vendor.mediatek.hardware.pq_aidl-V7-ndk.so',
        'vendor/lib64/hw/mt6789/android.hardware.graphics.allocator-V2-mediatek.so',
        'vendor/lib64/hw/mt6789/mapper.mediatek.so',
        'vendor/lib64/libcodec2_fsr.so',
        'vendor/lib64/libcodec2_vpp_AIMEMC_plugin.so',
        'vendor/lib64/libcodec2_vpp_AISR_plugin.so',
        'vendor/lib64/libgpud.so',
        'vendor/lib64/vendor.mediatek.hardware.camera.isphal-V1-ndk.so',
        'vendor/lib64/vendor.mediatek.hardware.pq_aidl-V7-ndk.so',
    ): aidl_fixup(('graphics.common', '6', '7')),
    'vendor/lib64/hw/hwcomposer.mtk_common.so': aidl_fixup(('graphics.common', '6', '7'))
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v36.so'),
    'vendor/lib64/mt6789/libcam.utils.sensorprovider.so': aidl_fixup(('sensors', '2', '3')),
    'vendor/lib64/hw/mt6789/vendor.mediatek.hardware.pq_aidl-impl.so': aidl_fixup(('sensors', '2', '3'))
        .replace_needed('libtinyxml2.so', 'libtinyxml2-v36.so'),
}  # fmt: skip

module = ExtractUtilsModule(
    'koto',
    'xiaomi',
    blob_fixups=blob_fixups,
    lib_fixups=lib_fixups,
    namespace_imports=namespace_imports,
    add_firmware_proprietary_file=True,
)

if __name__ == '__main__':
    utils = ExtractUtils.device(module)
    utils.run()
