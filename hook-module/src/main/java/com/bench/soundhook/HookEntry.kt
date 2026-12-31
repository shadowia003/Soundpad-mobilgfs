package com.bench.soundhook

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam

/**
 * Hooks android.media.AudioRecord inside the target app's process.
 * WebRTC's Java audio path (used by both Discord's and Roblox's voice chat)
 * bottoms out in one of these read() overloads, so hooking the framework
 * class here catches both apps without touching their own code.
 */
class HookEntry : IXposedHookLoadPackage {

    private val targetPackages = setOf("com.discord", "com.roblox.client")

    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        if (lpparam.packageName !in targetPackages) return

        XposedBridge.log("[SoundHook] attaching to ${lpparam.packageName}")

        val audioRecordClass = XposedHelpers.findClass(
            "android.media.AudioRecord",
            lpparam.classLoader
        )

        // read(byte[], int offsetInBytes, int sizeInBytes)
        XposedHelpers.findAndHookMethod(
            audioRecordClass, "read",
            ByteArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val read = param.result as? Int ?: return
                    if (read <= 0) return
                    val record = param.thisObject as android.media.AudioRecord
                    MixerClient.mixInto(record, param.args[0] as ByteArray, param.args[1] as Int, read)
                }
            }
        )

        // read(byte[], int, int, int readMode) — API 23+
        runCatching {
            XposedHelpers.findAndHookMethod(
                audioRecordClass, "read",
                ByteArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val read = param.result as? Int ?: return
                        if (read <= 0) return
                        val record = param.thisObject as android.media.AudioRecord
                        MixerClient.mixInto(record, param.args[0] as ByteArray, param.args[1] as Int, read)
                    }
                }
            )
        }

        // read(short[], int offsetInShorts, int sizeInShorts)
        XposedHelpers.findAndHookMethod(
            audioRecordClass, "read",
            ShortArray::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val read = param.result as? Int ?: return
                    if (read <= 0) return
                    val record = param.thisObject as android.media.AudioRecord
                    MixerClient.mixIntoShorts(record, param.args[0] as ShortArray, param.args[1] as Int, read)
                }
            }
        )

        // read(ByteBuffer, int sizeInBytes) — the path WebRTC's native audio device typically uses
        XposedHelpers.findAndHookMethod(
            audioRecordClass, "read",
            java.nio.ByteBuffer::class.java, Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val read = param.result as? Int ?: return
                    if (read <= 0) return
                    val record = param.thisObject as android.media.AudioRecord
                    MixerClient.mixIntoByteBuffer(record, param.args[0] as java.nio.ByteBuffer, read)
                }
            }
        )
    }
}
