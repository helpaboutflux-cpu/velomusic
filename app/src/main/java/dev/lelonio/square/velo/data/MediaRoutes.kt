package dev.lelonio.square.velo.data

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build

/**
 * The speakers this phone can play through: Bluetooth, a headset, a cast route (v2.7.0).
 *
 * `AudioManager` names every output the phone has right now - Bluetooth headphones, a car, a
 * dock, USB, the speaker - which is the same list the phone's own volume panel shows. The
 * framework `MediaRouter` is asked only for the route that is actually in use, and selecting
 * the default route is how the sound comes back to this phone. A Chromecast is a route the
 * system itself provides; without the Google Cast SDK this app cannot open a new cast
 * session, and the sheet does not pretend otherwise.
 *
 * The volume is the media stream's, which is what a Bluetooth speaker hears.
 */
data class MediaDevice(
    val id: String,
    val name: String,
    /** "bluetooth", "cast", "usb", "speaker", "headset", "other". */
    val kind: String,
    val selected: Boolean,
    /** True for a device that can be left for the phone's speaker. */
    val canDisconnect: Boolean
) {
    val label: String
        get() = when (kind) {
            "bluetooth" -> "블루투스"
            "cast" -> "캐스트"
            "usb" -> "USB"
            "headset" -> "이어폰"
            "speaker" -> "이 기기"
            else -> "오디오 기기"
        }
}

object MediaRoutes {

    private fun audioManager(context: Context): AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun router(context: Context): MediaRouter =
        context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as MediaRouter

    /** Every output the phone can use now, the one in use marked. */
    fun devices(context: Context): List<MediaDevice> {
        val out = ArrayList<MediaDevice>()
        val manager = audioManager(context)
        val bluetoothOn = runCatching { manager.isBluetoothA2dpOn }.getOrDefault(false)
        val wiredOn = runCatching { manager.isWiredHeadsetOn }.getOrDefault(false)
        // The route the system says it is playing through, when it is a remote one (a cast
        // screen, a remote speaker the system has selected).
        val remote = runCatching {
            val selected = router(context).getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
            selected.takeIf {
                it.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE ||
                    it.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_TV ||
                    it.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH
            }
        }.getOrNull()

        out.add(
            MediaDevice(
                id = "speaker",
                name = "이 기기 스피커",
                kind = "speaker",
                selected = !bluetoothOn && !wiredOn && remote == null,
                canDisconnect = false
            )
        )
        if (remote != null) {
            out.add(
                MediaDevice(
                    id = "route",
                    name = remote.getName()?.toString()?.takeIf { it.isNotBlank() } ?: "캐스트 기기",
                    kind = if (remote.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) "bluetooth" else "cast",
                    selected = true,
                    canDisconnect = remote.playbackType == MediaRouter.RouteInfo.PLAYBACK_TYPE_REMOTE
                )
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .filter { it.isSink }
                    .forEach { info ->
                        val kind = kindOf(info)
                        if (kind == "speaker") return@forEach
                        out.add(
                            MediaDevice(
                                id = bluetoothId(info),
                                name = nameOf(info),
                                kind = kind,
                                selected = when (kind) {
                                    "bluetooth" -> bluetoothOn
                                    "headset", "usb" -> wiredOn
                                    else -> false
                                },
                                canDisconnect = kind == "bluetooth" || kind == "cast"
                            )
                        )
                    }
            }
        }
        return out
            .distinctBy { it.name.lowercase() + it.kind }
            .sortedWith(compareByDescending<MediaDevice> { it.selected }.thenBy { it.kind })
    }

    private fun bluetoothId(info: AudioDeviceInfo): String = "bt:" + info.id

    private fun kindOf(info: AudioDeviceInfo): String = when (info.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "bluetooth"
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET -> "usb"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "headset"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "speaker"
        else -> "other"
    }

    private fun nameOf(info: AudioDeviceInfo): String {
        val product = runCatching { info.productName?.toString() }.getOrNull()
        return product?.takeIf { it.isNotBlank() } ?: "오디오 기기"
    }

    /**
     * Moves the sound to a device, or back to the phone.
     *
     * The system router is the switch: selecting its default live-audio route is how a
     * listener leaves a Bluetooth speaker or a cast screen and hears the phone again. The
     * Bluetooth link itself is the system's to close - Android's public API does not let an
     * app disconnect another app's A2DP profile - so the sheet says "이 기기로" rather than
     * claiming a disconnection it cannot make (v2.7.0).
     */
    fun select(context: Context, device: MediaDevice): String {
        if (device.kind == "speaker" || device.kind == "bluetooth" || device.kind == "cast") {
            return runCatching {
                val router = router(context)
                router.selectRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, router.getDefaultRoute())
                if (device.kind == "speaker") "이 기기 스피커로 재생합니다"
                else "${device.name} 대신 이 기기에서 재생합니다"
            }.getOrElse { "재생 기기를 바꾸지 못했습니다" }
        }
        return "${device.name}은(는) 이미 연결돼 있습니다"
    }

    /** The media stream's volume, 0..max. */
    fun volume(context: Context): Int =
        runCatching { audioManager(context).getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)

    fun maxVolume(context: Context): Int =
        runCatching { audioManager(context).getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15)

    fun setVolume(context: Context, value: Int) {
        val max = maxVolume(context)
        runCatching {
            audioManager(context).setStreamVolume(
                AudioManager.STREAM_MUSIC,
                value.coerceIn(0, max),
                0
            )
        }
    }

    /** "블루투스 · 재생 중" style line under a device's name. */
    fun stateLine(device: MediaDevice): String =
        if (device.selected) "${device.label} · 재생 중" else device.label

}
