# Mesa Android integration

`FCL/libs/mesa-26.3.2-release.aar` contains Android API 29 libraries for
`arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`. Every ABI includes
`libEGL_mesa.so`, `libgallium_dri.so`, `libvulkan_freedreno.so`, `libepoxy.so`,
`libvirglrenderer.so`, and `libvirgl_test_server.so`. Gallium includes Zink,
VirGL, and Freedreno. Turnip is a separate Vulkan driver. Native libraries
use 16 KB ELF LOAD alignment. Mesa EGL keeps its suffixed SONAME to coexist
with Android's system EGL. The launcher builds its own `libglxshim.so`.

Bundled renderers are available on Android 10 and later. Their environment IDs
are `mesa_gallium_zink`, `mesa_gallium_virgl`, and `mesa_gallium_freedreno`.
EGL window bridges request a desktop OpenGL compatibility context. VirGL uses
surfaceless EGL on the client and vtest Android ABI 1 for presentation.
Freedreno accesses KGSL directly and requires suitable Adreno hardware.

External renderer and Vulkan driver plugins remain supported. Legacy renderer
IDs are normalized while retaining their original backend:

| Legacy plugin ID | Runtime ID |
| --- | --- |
| `opengles3_desktopgl_zink_kopper` | `mesa_gallium_zink` |
| `vulkan_zink` | `osmesa_gallium_zink` |
| `gallium_virgl` | `osmesa_gallium_virgl` |
| `gallium_freedreno` | `osmesa_gallium_freedreno` |
| `custom_gallium` | `osmesa_gallium_custom` |

Plugins can supply their own GL/EGL libraries, dependencies through `DLOPEN`,
OSMesa through `LIB_MESA_NAME`, and a vtest library through `VIRGL_TEST_SERVER`.
New EGL VirGL plugins must provide vtest Android ABI 1. Existing OSMesa plugins
keep their legacy bridge. No renderer libraries are stored in assets.

The AAR contains source revisions, per-library SHA-256 hashes, dependency lists,
and license texts under `META-INF`. Build tooling is in the companion environment
at `Envi/mesa-android/build-fcl.ps1`, `build-fcl-virgl.ps1`, and `package-fcl.py`.
Builds use the modified Mesa, virglrenderer, and epoxy source trees directly.

Validation on Adreno 735 / Android 16 covered all three arm64 window paths using
the packaged FCL native bridge: pixel readback, GLSL 120 compilation, buffer swap,
shared contexts, and teardown. Four-ABI APK assembly and ELF dependency checks
passed. Other ABIs were cross-compiled and inspected, not executed. This check
does not establish Minecraft shader-pack or cross-GPU compatibility.
