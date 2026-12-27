package com.example.game.net

import com.example.game.model.LobbyPlayer
import com.example.game.model.TrackId
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

sealed interface LanPacket {
    data class Join(
        val name: String,
        val bodyColorArgb: Int,
        val accentColorArgb: Int
    ) : LanPacket

    data class JoinAck(
        val accepted: Boolean,
        val assignedPlayerId: Int,
        val trackId: Int,
        val errorCode: Int
    ) : LanPacket

    data class LobbyState(
        val trackId: Int,
        val aiFillEnabled: Boolean,
        val players: List<LobbyPlayer>
    ) : LanPacket

    data class Start(
        val trackId: Int,
        val countdownMs: Int,
        val gridSlots: List<Pair<Int, Int>> // playerId -> slotIndex
    ) : LanPacket

    data class State(
        val playerId: Int,
        val sequenceNum: Int,
        val x: Float,
        val y: Float,
        val z: Float,
        val headingYaw: Float,
        val speed: Float,
        val wheelSteer: Float,
        val lap: Int,
        val raceProgress: Float,
        val finished: Boolean
    ) : LanPacket

    data class Leave(val playerId: Int) : LanPacket
}

object PacketCodec {
    private const val MAGIC_0: Byte = 'T'.code.toByte()
    private const val MAGIC_1: Byte = 'Z'.code.toByte()
    private const val MAGIC_2: Byte = '0'.code.toByte()
    private const val MAGIC_3: Byte = '1'.code.toByte()
    private const val PROTOCOL_VERSION: Byte = 1

    const val TYPE_JOIN: Byte = 1
    const val TYPE_JOIN_ACK: Byte = 2
    const val TYPE_LOBBY_STATE: Byte = 3
    const val TYPE_START: Byte = 4
    const val TYPE_STATE: Byte = 5
    const val TYPE_LEAVE: Byte = 6

    private const val HEADER_SIZE = 6 // 4 magic + 1 version + 1 type
    private const val MAX_NAME_BYTES = 24
    private const val MAX_COORD = 5000f
    private const val MAX_SPEED = 120f

    fun isNewerSequence(incoming: Int, last: Int): Boolean {
        if (last < 0) return true
        val diff = incoming - last
        return diff > 0 && diff < 1_000_000
    }

    fun encode(packet: LanPacket): ByteArray {
        val buf = ByteBuffer.allocate(512).order(ByteOrder.BIG_ENDIAN)
        buf.put(MAGIC_0).put(MAGIC_1).put(MAGIC_2).put(MAGIC_3)
        buf.put(PROTOCOL_VERSION)

        when (packet) {
            is LanPacket.Join -> {
                buf.put(TYPE_JOIN)
                writeString(buf, packet.name.take(16))
                buf.putInt(packet.bodyColorArgb)
                buf.putInt(packet.accentColorArgb)
            }
            is LanPacket.JoinAck -> {
                buf.put(TYPE_JOIN_ACK)
                buf.put(if (packet.accepted) 1 else 0)
                buf.put(packet.assignedPlayerId.toByte())
                buf.put(packet.trackId.toByte())
                buf.put(packet.errorCode.toByte())
            }
            is LanPacket.LobbyState -> {
                buf.put(TYPE_LOBBY_STATE)
                buf.put(packet.trackId.toByte())
                buf.put(if (packet.aiFillEnabled) 1 else 0)
                val players = packet.players.take(4)
                buf.put(players.size.toByte())
                for (p in players) {
                    buf.put(p.playerId.toByte())
                    buf.put(p.slot.toByte())
                    buf.putInt(p.bodyColorArgb)
                    buf.putInt(p.accentColorArgb)
                    var flags = 0
                    if (p.isHost) flags = flags or 1
                    if (p.isAi) flags = flags or 2
                    if (p.connected) flags = flags or 4
                    buf.put(flags.toByte())
                    writeString(buf, p.name.take(16))
                }
            }
            is LanPacket.Start -> {
                buf.put(TYPE_START)
                buf.put(packet.trackId.toByte())
                buf.putInt(packet.countdownMs.coerceIn(1000, 10000))
                val slots = packet.gridSlots.take(4)
                buf.put(slots.size.toByte())
                for ((pid, slot) in slots) {
                    buf.put(pid.toByte())
                    buf.put(slot.toByte())
                }
            }
            is LanPacket.State -> {
                buf.put(TYPE_STATE)
                buf.put(packet.playerId.toByte())
                buf.putInt(packet.sequenceNum)
                buf.putFloat(packet.x)
                buf.putFloat(packet.y)
                buf.putFloat(packet.z)
                buf.putFloat(packet.headingYaw)
                buf.putFloat(packet.speed)
                buf.putFloat(packet.wheelSteer)
                buf.put(packet.lap.coerceIn(1, 20).toByte())
                buf.putFloat(packet.raceProgress)
                buf.put(if (packet.finished) 1 else 0)
            }
            is LanPacket.Leave -> {
                buf.put(TYPE_LEAVE)
                buf.put(packet.playerId.toByte())
            }
        }

        val out = ByteArray(buf.position())
        buf.flip()
        buf.get(out)
        return out
    }

    fun decode(bytes: ByteArray, length: Int = bytes.size): LanPacket? {
        if (length < HEADER_SIZE || length > bytes.size) return null
        val buf = ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.BIG_ENDIAN)
        if (buf.get() != MAGIC_0 || buf.get() != MAGIC_1 || buf.get() != MAGIC_2 || buf.get() != MAGIC_3) {
            return null
        }
        val version = buf.get()
        if (version != PROTOCOL_VERSION) return null
        val type = buf.get()

        return try {
            when (type) {
                TYPE_JOIN -> {
                    val name = readString(buf) ?: return null
                    if (buf.remaining() < 8) return null
                    val body = buf.int
                    val accent = buf.int
                    LanPacket.Join(name.ifBlank { "Driver" }, body, accent)
                }
                TYPE_JOIN_ACK -> {
                    if (buf.remaining() < 4) return null
                    val accepted = buf.get().toInt() != 0
                    val playerId = buf.get().toInt() and 0xFF
                    val trackId = buf.get().toInt() and 0xFF
                    val errorCode = buf.get().toInt() and 0xFF
                    LanPacket.JoinAck(accepted, playerId, trackId, errorCode)
                }
                TYPE_LOBBY_STATE -> {
                    if (buf.remaining() < 3) return null
                    val trackId = TrackId.fromId(buf.get().toInt() and 0xFF).id
                    val aiFill = buf.get().toInt() != 0
                    val count = (buf.get().toInt() and 0xFF).coerceAtMost(4)
                    val list = ArrayList<LobbyPlayer>(count)
                    for (i in 0 until count) {
                        if (buf.remaining() < 12) return null
                        val pid = buf.get().toInt() and 0xFF
                        val slot = buf.get().toInt() and 0xFF
                        val body = buf.int
                        val accent = buf.int
                        val flags = buf.get().toInt() and 0xFF
                        val name = readString(buf) ?: return null
                        list.add(
                            LobbyPlayer(
                                playerId = pid,
                                slot = slot,
                                name = name.ifBlank { "Driver $slot" },
                                bodyColorArgb = body,
                                accentColorArgb = accent,
                                isHost = (flags and 1) != 0,
                                isAi = (flags and 2) != 0,
                                connected = (flags and 4) != 0
                            )
                        )
                    }
                    LanPacket.LobbyState(trackId, aiFill, list)
                }
                TYPE_START -> {
                    if (buf.remaining() < 6) return null
                    val trackId = TrackId.fromId(buf.get().toInt() and 0xFF).id
                    val countdownMs = buf.int.coerceIn(1000, 10000)
                    val count = (buf.get().toInt() and 0xFF).coerceAtMost(4)
                    if (buf.remaining() < count * 2) return null
                    val slots = ArrayList<Pair<Int, Int>>(count)
                    for (i in 0 until count) {
                        val pid = buf.get().toInt() and 0xFF
                        val slot = buf.get().toInt() and 0xFF
                        slots.add(pid to slot)
                    }
                    LanPacket.Start(trackId, countdownMs, slots)
                }
                TYPE_STATE -> {
                    if (buf.remaining() < 35) return null
                    val pid = buf.get().toInt() and 0xFF
                    val seq = buf.int
                    val x = buf.float
                    val y = buf.float
                    val z = buf.float
                    val yaw = buf.float
                    val speed = buf.float
                    val steer = buf.float
                    val lap = (buf.get().toInt() and 0xFF).coerceIn(1, 20)
                    val progress = buf.float
                    val finished = buf.get().toInt() != 0

                    if (!x.isFinite() || !y.isFinite() || !z.isFinite() ||
                        !yaw.isFinite() || !speed.isFinite() || !steer.isFinite() || !progress.isFinite()
                    ) {
                        return null
                    }
                    if (x !in -MAX_COORD..MAX_COORD || y !in -200f..500f || z !in -MAX_COORD..MAX_COORD) {
                        return null
                    }
                    LanPacket.State(
                        playerId = pid,
                        sequenceNum = seq,
                        x = x,
                        y = y,
                        z = z,
                        headingYaw = yaw,
                        speed = speed.coerceIn(-MAX_SPEED, MAX_SPEED),
                        wheelSteer = steer.coerceIn(-1.2f, 1.2f),
                        lap = lap,
                        raceProgress = progress.coerceIn(-2f, 30f),
                        finished = finished
                    )
                }
                TYPE_LEAVE -> {
                    if (buf.remaining() < 1) return null
                    LanPacket.Leave(buf.get().toInt() and 0xFF)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeString(buf: ByteBuffer, value: String) {
        val raw = value.toByteArray(StandardCharsets.UTF_8)
        val len = raw.size.coerceAtMost(MAX_NAME_BYTES)
        buf.put(len.toByte())
        buf.put(raw, 0, len)
    }

    private fun readString(buf: ByteBuffer): String? {
        if (buf.remaining() < 1) return null
        val len = buf.get().toInt() and 0xFF
        if (len > MAX_NAME_BYTES || buf.remaining() < len) return null
        val bytes = ByteArray(len)
        buf.get(bytes)
        return String(bytes, StandardCharsets.UTF_8)
    }
}
