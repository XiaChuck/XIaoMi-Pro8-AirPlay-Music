package com.plx.lx04cast.dlna

/**
 * A DLNA media renderer's control logic: turns AVTransport, RenderingControl and
 * ConnectionManager actions into calls on a [Target] (the player) and answers from its state.
 * Thread-safe; actions arrive on the HTTP server's threads.
 */
class DlnaRenderer(private val target: Target) {
    /** What the renderer drives; implemented by the app's player. */
    interface Target {
        /**
         * Before an action that changes what plays (casting, playback, volume) from the device
         * at [address] ([sender] is its app): throws [Soap.Fault] to refuse it, e.g. for a
         * blocked device, or another while one is casting. [opening] for SetAVTransportURI.
         */
        fun authorize(address: String, sender: String, opening: Boolean) {}
        /** A new media URL from SetAVTransportURI, once [authorize]d. */
        fun open(url: String, media: DlnaMedia)
        fun openQueued(url: String, media: DlnaMedia, autoplay: Boolean) {
            open(url, media)
            if (!autoplay) pause()
        }
        fun onQueueChanged() {}
        fun play()
        fun pause()
        fun stop()
        fun seek(positionSec: Double)
        fun setVolume(percent: Int)
        fun setMuted(muted: Boolean)
        fun status(): Status
    }

    /** [state] is one of [DlnaState.TRANSPORT_STATES]; [volume] 0-100. */
    data class Status(
        val state: String,
        val positionSec: Double = 0.0,
        val durationSec: Double = 0.0,
        val volume: Int = 100,
        val muted: Boolean = false
    )

    private var uri = ""
    private var metadata = ""
    private data class Entry(val uri: String, val metadata: String, val media: DlnaMedia)
    private val queue = mutableListOf<Entry>()
    private var index = -1
    private var owner = ""
    @Volatile var queueFlags = 0
        private set

    private fun refreshQueue() {
        queueFlags = (if (index > 0) 1 else 0) or (if (index >= 0 && index + 1 < queue.size) 2 else 0)
        target.onQueueChanged()
    }

    @Synchronized
    fun skip(forward: Boolean, autoplay: Boolean? = null): Boolean {
        val i = index + if (forward) 1 else -1
        val entry = queue.getOrNull(i) ?: return false
        val shouldPlay = autoplay ?: (target.status().state != DlnaState.PAUSED)
        target.openQueued(entry.uri, entry.media, shouldPlay)
        uri = entry.uri
        metadata = entry.metadata
        index = i
        refreshQueue()
        return true
    }

    @Synchronized
    fun completed(url: String): Boolean = uri == url && skip(true, true)


    /**
     * The out arguments of [action] on [service], in SCPD order; throws [Soap.Fault]. [sender]
     * is the requesting app ([DlnaSender]), kept with the media it casts; [address] the device
     * it runs on, which the [Target] authorizes for actions that change what plays.
     */
    @Synchronized
    fun handle(
        service: UpnpDescriptions.Service,
        action: Soap.Action,
        sender: String = "",
        address: String = ""
    ): List<Pair<String, String>> {
        if (action.name in CHANGING_ACTIONS) {
            val app = sender.ifEmpty { DlnaSender.fromUrl(action.args["CurrentURI"]) }
            target.authorize(address, app, opening = action.name == "SetAVTransportURI")
        }
        return when (service) {
            UpnpDescriptions.AV_TRANSPORT -> avTransport(action, sender, address)
            UpnpDescriptions.RENDERING_CONTROL -> renderingControl(action)
            else -> connectionManager(action)
        }
    }

    /**
     * The evented state of [service] (GENA LastChange): what subscribers are told whenever it
     * changes. Positions aren't evented; control points poll GetPositionInfo for them.
     */
    @Synchronized
    fun eventValues(service: UpnpDescriptions.Service): List<Pair<String, String>> {
        val status = target.status()
        return when (service) {
            UpnpDescriptions.AV_TRANSPORT -> listOf(
                "TransportState" to transportState(status),
                "TransportStatus" to "OK",
                "CurrentTransportActions" to transportActions(status),
                "AVTransportURI" to uri,
                "CurrentTrackURI" to uri,
                "CurrentMediaDuration" to DlnaState.formatTime(status.durationSec),
                "CurrentTrackDuration" to DlnaState.formatTime(status.durationSec)
            )
            UpnpDescriptions.RENDERING_CONTROL -> listOf(
                "Volume" to status.volume.toString(),
                "Mute" to if (status.muted) "1" else "0"
            )
            else -> emptyList()
        }
    }

    private fun transportState(status: Status) = if (uri.isEmpty()) DlnaState.NO_MEDIA else status.state

    private fun transportActions(status: Status) = listOfNotNull(
        when (status.state) {
            DlnaState.PLAYING -> "Pause,Stop,Seek"
            DlnaState.PAUSED -> "Play,Stop,Seek"
            else -> if (uri.isEmpty()) null else "Play"
        },
        "Previous".takeIf { queueFlags and 1 != 0 },
        "Next".takeIf { queueFlags and 2 != 0 }
    ).joinToString(",")

    private fun avTransport(action: Soap.Action, sender: String, address: String): List<Pair<String, String>> {
        val status = target.status()
        return when (action.name) {
            "SetAVTransportURI" -> {
                val url = action.args["CurrentURI"]?.trim().orEmpty()
                if (url.isEmpty()) throw Soap.Fault(714, "Illegal MIME-type")
                val newMetadata = action.args["CurrentURIMetaData"].orEmpty()
                val app = sender.ifEmpty { DlnaSender.fromUrl(url) }
                val media = DlnaMedia.parse(newMetadata, url).copy(sender = app)
                // Pictures aren't shown (nor offered in GetProtocolInfo): refused, not played as a video that ends at once.
                if (media.isImage) throw Soap.Fault(714, "Illegal MIME-type")
                target.open(url, media)
                uri = url
                metadata = newMetadata
                owner = address
                queue.clear()
                queue.add(Entry(url, newMetadata, media))
                index = 0
                refreshQueue()
                emptyList()
            }
            "SetNextAVTransportURI" -> {
                if (index < 0) throw Soap.Fault(701, "No current track")
                if (owner.isNotEmpty() && owner != address) throw Soap.Fault(701, "Not the current controller")
                val url = action.args["NextURI"]?.trim() ?: throw Soap.Fault(402, "Invalid Args")
                val raw = action.args["NextURIMetaData"].orEmpty()
                val entry = if (url.isEmpty()) null else {
                    val parsed = runCatching { java.net.URI(url) }.getOrNull()
                    if (parsed?.scheme?.lowercase() !in setOf("http", "https") || parsed?.host.isNullOrBlank() || parsed?.rawUserInfo != null)
                        throw Soap.Fault(714, "Invalid audio URL")
                    val media = DlnaMedia.parse(raw, url).copy(sender = sender.ifEmpty { DlnaSender.fromUrl(url) })
                    if (!media.isAudio) throw Soap.Fault(714, "Only audio is supported")
                    Entry(url, raw, media)
                }
                while (queue.size > index + 1) queue.removeAt(queue.lastIndex)
                if (entry != null) queue.add(entry)
                if (queue.size > 32) { queue.removeAt(0); index-- }
                refreshQueue()
                emptyList()
            }
            "Play" -> {
                if (uri.isEmpty()) throw Soap.Fault(701, "Transition not available")
                target.play()
                emptyList()
            }
            "Pause" -> { target.pause(); emptyList() }
            "Stop" -> { target.stop(); emptyList() }
            "Seek" -> {
                val unit = action.args["Unit"].orEmpty()
                if (unit != "REL_TIME" && unit != "ABS_TIME") throw Soap.Fault(710, "Seek mode not supported")
                val position = DlnaState.parseTime(action.args["Target"]) ?: throw Soap.Fault(711, "Illegal seek target")
                target.seek(position)
                emptyList()
            }
            "Next", "Previous" -> {
                if (!skip(action.name == "Next")) throw Soap.Fault(701, "Transition not available")
                emptyList()
            }
            "GetTransportInfo" -> listOf(
                "CurrentTransportState" to transportState(status),
                "CurrentTransportStatus" to "OK",
                "CurrentSpeed" to "1"
            )
            "GetPositionInfo" -> {
                val position = DlnaState.formatTime(status.positionSec)
                listOf(
                    "Track" to (index + 1).toString(),
                    "TrackDuration" to DlnaState.formatTime(status.durationSec),
                    "TrackMetaData" to metadata,
                    "TrackURI" to uri,
                    "RelTime" to position,
                    "AbsTime" to position,
                    "RelCount" to "2147483647",
                    "AbsCount" to "2147483647"
                )
            }
            "GetMediaInfo" -> listOf(
                "NrTracks" to queue.size.toString(),
                "MediaDuration" to DlnaState.formatTime(status.durationSec),
                "CurrentURI" to uri,
                "CurrentURIMetaData" to metadata,
                "NextURI" to queue.getOrNull(index + 1)?.uri.orEmpty(),
                "NextURIMetaData" to queue.getOrNull(index + 1)?.metadata.orEmpty(),
                "PlayMedium" to "NETWORK",
                "RecordMedium" to "NOT_IMPLEMENTED",
                "WriteStatus" to "NOT_IMPLEMENTED"
            )
            "GetDeviceCapabilities" -> listOf(
                "PlayMedia" to "NETWORK",
                "RecMedia" to "NOT_IMPLEMENTED",
                "RecQualityModes" to "NOT_IMPLEMENTED"
            )
            "GetTransportSettings" -> listOf("PlayMode" to "NORMAL", "RecQualityMode" to "NOT_IMPLEMENTED")
            "GetCurrentTransportActions" -> listOf("Actions" to transportActions(status))
            else -> throw Soap.Fault(401, "Invalid Action")
        }
    }

    private fun renderingControl(action: Soap.Action): List<Pair<String, String>> {
        val status = target.status()
        return when (action.name) {
            "GetVolume" -> listOf("CurrentVolume" to status.volume.toString())
            "SetVolume" -> {
                val volume = action.args["DesiredVolume"]?.trim()?.toIntOrNull()?.takeIf { it in 0..100 }
                    ?: throw Soap.Fault(402, "Invalid Args")
                target.setVolume(volume)
                emptyList()
            }
            "GetMute" -> listOf("CurrentMute" to if (status.muted) "1" else "0")
            "SetMute" -> {
                target.setMuted(action.args["DesiredMute"]?.trim().let { it == "1" || it.equals("true", ignoreCase = true) })
                emptyList()
            }
            "ListPresets" -> listOf("CurrentPresetNameList" to "FactoryDefaults")
            "SelectPreset" -> emptyList()
            else -> throw Soap.Fault(401, "Invalid Action")
        }
    }

    private fun connectionManager(action: Soap.Action): List<Pair<String, String>> = when (action.name) {
        "GetProtocolInfo" -> listOf("Source" to "", "Sink" to DlnaState.sinkProtocolInfo(android.os.Build.VERSION.SDK_INT))
        "GetCurrentConnectionIDs" -> listOf("ConnectionIDs" to "0")
        "GetCurrentConnectionInfo" -> listOf(
            "RcsID" to "0", "AVTransportID" to "0", "ProtocolInfo" to "", "PeerConnectionManager" to "",
            "PeerConnectionID" to "-1", "Direction" to "Input", "Status" to "OK"
        )
        else -> throw Soap.Fault(401, "Invalid Action")
    }

    private companion object {
        /** Actions that change what plays; queries (GetPositionInfo, …) are answered to anyone. */
        val CHANGING_ACTIONS = setOf(
            "SetAVTransportURI", "SetNextAVTransportURI", "Play", "Pause", "Stop", "Seek", "Next", "Previous",
            "SetVolume", "SetMute", "SelectPreset"
        )
    }
}
