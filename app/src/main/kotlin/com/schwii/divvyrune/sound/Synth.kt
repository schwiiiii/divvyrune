package com.schwii.divvyrune.sound

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * A small software synth: the voices [Note]s ask for, through a stereo bus with a room (a Freeverb-style reverb), an
 * echo, a lowpass, a flange, and a gentle compressor. Pure Kotlin, so it renders the same in tests as on a phone.
 * [play] may be called from any thread; [render] runs on the audio thread.
 */
class Synth(val rate: Int) {
    private class Pending(val note: Note, val at: Long)
    private val queue = ConcurrentLinkedQueue<Pending>()
    @Volatile private var target = Mix()
    @Volatile var rendered = 0L; private set
    /** The most notes ringing at once; past it the oldest is cut (the sound lab tunes it). */
    @Volatile var maxVoices = MAX_VOICES
    /** Saturation and bit crush on the way out, 0 to 1 (the sound lab tunes them). */
    @Volatile var drive = 0f
    @Volatile var crush = 0f
    /** The compressor's threshold and the gain after it, the low cut (Hz), the echo repeats' darkening (Hz), the flange's feedback. */
    @Volatile var threshold = 0.1f
    @Volatile var makeup = 2.2f
    @Volatile var lowCut = 35f
    @Volatile var echoTone = 2400f
    @Volatile var flangeFeedback = 0.5f

    /** Takes the bus settings from [r] (the sound lab tunes them). */
    fun tune(r: Recipe) {
        maxVoices = r.synthVoices; drive = r.drive; crush = r.crush
        threshold = r.compress.coerceAtLeast(0.005f); makeup = r.makeup; lowCut = r.lowCut; echoTone = r.echoTone
        flangeFeedback = r.flangeFeedback.coerceIn(0f, 0.95f)
        room.size = r.roomSize.coerceIn(0f, 0.98f); room.damp = r.roomDamp.coerceIn(0f, 1f)
    }

    private val voices = ArrayList<Voice>()
    private val pending = ArrayList<Pending>()

    /** How long after it renders a sound is heard (s): the output's buffer, the mixer and Bluetooth, as measured. */
    @Volatile var outputDelay = 0f
    /** Seconds added to (or taken from) [outputDelay], for an output that reports it wrong. */
    @Volatile var extraDelay = 0f

    /**
     * Starts [notes] after each one's own delay, heading the effects for [mix]. Each starts as much earlier than its
     * delay as the output lags, so it's heard on time. Notes are never bunched: if the first is due sooner than the
     * lag, they all start that much later together, keeping their spacing (the game hands notes over a few ticks
     * ahead, so that only happens while stepping).
     */
    fun play(notes: List<Note>, mix: Mix) {
        val now = rendered
        val lead = min(max(0f, outputDelay + extraDelay), notes.minOfOrNull { it.delay }?.coerceAtLeast(0f) ?: 0f)
        for (n in notes) queue.add(Pending(n, now + ((n.delay - lead) * rate).toLong()))
        target = mix
    }

    /** Forgets every note not yet started (the game paused, or the build changed); ringing notes ring on. */
    fun drop() { queue.clear(); dropping = true }
    @Volatile private var dropping = false

    /** Lets the effects head for [mix] without new notes. */
    fun steer(mix: Mix) { target = mix }

    // ---------- the bus ----------
    private var master = 0f; private var cutoff = 18000f; private var rev = 0f; private var echo = 0f
    private var echoFb = 0.3f; private var echoTime = 0.5f; private var flange = 0f; private var flRate = 0.11f; private var lift = 0f
    // low lift: the bass alone, saturated into overtones a small speaker can play, the bass itself taken back out
    private val liftLpL = Biquad().apply { lowpass(250f, 0.7f, rate) }; private val liftLpR = Biquad().apply { lowpass(250f, 0.7f, rate) }
    private val liftHpL = Biquad().apply { highpass(220f, 0.7f, rate) }; private val liftHpR = Biquad().apply { highpass(220f, 0.7f, rate) }
    private val lpL = Biquad(); private val lpR = Biquad()
    private val room = Room(rate)
    private val echoL = FloatArray(rate * 4 + 2); private val echoR = FloatArray(rate * 4 + 2)
    private var echoW = 0
    private var echoSamples = 0.5f * rate
    private var echoLpL = 0f; private var echoLpR = 0f
    private val flL = FloatArray(rate / 40 + 2); private val flR = FloatArray(rate / 40 + 2)
    private var flW = 0
    private var flPhase = 0.0
    private var comp = 0f
    private var hpL = 0f; private var hpR = 0f
    private var quiet = 0L

    private val busL = FloatArray(BLOCK); private val busR = FloatArray(BLOCK)

    /** Fills [out] with [frames] interleaved stereo frames. */
    fun render(out: FloatArray, frames: Int) {
        var off = 0
        while (off < frames) {
            val n = min(BLOCK, frames - off)
            block(out, off, n)
            off += n
        }
    }

    private fun glide(cur: Float, to: Float, tau: Float, n: Int) = cur + (to - cur) * (1 - exp(-n.toFloat() / (rate * tau)))

    private fun block(out: FloatArray, off: Int, n: Int) {
        val start = rendered
        if (dropping) { dropping = false; pending.clear() }
        while (true) pending += queue.poll() ?: break
        val it = pending.iterator()
        while (it.hasNext()) {
            val p = it.next()
            if (p.at < start + n) { voices += Voice.of(p.note, rate, max(0, (p.at - start).toInt())); it.remove() }
        }
        // past the cap, the quietest ringing note goes (not the oldest: a long ring outlasts many short ones)
        while (voices.size > maxVoices) voices.remove(voices.minBy { it.level })
        val m = target
        master = glide(master, m.master, 0.3f, n)
        cutoff = glide(cutoff, m.cutoff, 0.5f, n)
        rev = glide(rev, m.reverb, 1.2f, n)
        echo = glide(echo, m.echo, 1.2f, n)
        echoFb = glide(echoFb, m.echoFeedback, 0.5f, n)
        echoTime = glide(echoTime, m.echoTime, 0.6f, n)
        flange = glide(flange, m.flange, 0.5f, n)
        flRate = glide(flRate, m.flangeRate, 0.5f, n)
        lift = glide(lift, m.lift, 0.05f, n)

        busL.fill(0f, 0, n); busR.fill(0f, 0, n)
        val vi = voices.iterator()
        while (vi.hasNext()) if (!vi.next().render(busL, busR, n)) vi.remove()

        // asleep: nothing playing and every tail long gone
        if (voices.isEmpty() && pending.isEmpty()) quiet += n else quiet = 0
        if (quiet > rate * 8L) { out.fill(0f, off * 2, (off + n) * 2); rendered += n; return }

        lpL.lowpass(cutoff.coerceIn(40f, rate * 0.45f), 0.5f, rate); lpR.copy(lpL)
        val echoTarget = (echoTime * rate).coerceIn(1f, echoL.size - 2f)
        val flDepth = 0.0022f * rate; val flBase = 0.003f * rate
        val lpA = 1 - exp(-2 * PI.toFloat() * echoTone.coerceIn(100f, rate * 0.45f) / rate)
        val hpA = 1 - exp(-2 * PI.toFloat() * lowCut.coerceIn(1f, 1000f) / rate)
        val thr = threshold; val gainOut = makeup; val flFb = flangeFeedback
        for (i in 0 until n) {
            val dl = busL[i]; val dr = busR[i]
            // room
            room.process(dl * rev, dr * rev)
            // echo: a darkened repeat that feeds back
            echoSamples += (echoTarget - echoSamples) * 0.0005f
            val eL = readFrac(echoL, echoW, echoSamples); val eR = readFrac(echoR, echoW, echoSamples)
            echoLpL += (eL - echoLpL) * lpA; echoLpR += (eR - echoLpR) * lpA
            echoL[echoW] = dl * echo + echoLpL * echoFb; echoR[echoW] = dr * echo + echoLpR * echoFb
            echoW = (echoW + 1) % echoL.size
            // master: everything through the lowpass
            var l = (dl + room.outL + echoLpL) * master
            var r = (dr + room.outR + echoLpR) * master
            l = lpL.process(l); r = lpR.process(r)
            // flange: a short swept delay with feedback
            flPhase += flRate / rate
            if (flPhase > 1) flPhase -= 1
            val d = flBase + flDepth * sin(2 * PI * flPhase).toFloat()
            val fL = readFrac(flL, flW, d); val fR = readFrac(flR, flW, d)
            flL[flW] = l + fL * flFb; flR[flW] = r + fR * flFb
            flW = (flW + 1) % flL.size
            l += fL * flange; r += fR * flange
            l += liftHpL.process(tanh(6 * liftLpL.process(l - fL * flange))) * lift
            r += liftHpR.process(tanh(6 * liftLpR.process(r - fR * flange))) * lift
            // compressor, then a soft ceiling
            val peak = max(abs(l), abs(r))
            comp += (peak - comp) * if (peak > comp) ATTACK else RELEASE
            val g = if (comp > thr) (thr * (comp / thr).pow(0.25f)) / comp else 1f
            // a gentle low cut under everything, then out
            l *= g * gainOut; r *= g * gainOut
            if (drive > 0f) { val k = 1 + 9 * drive; val t = tanh(k); l = tanh(k * l) / t; r = tanh(k * r) / t }
            if (crush > 0f) { val q = 2f / 2f.pow(16 - 13 * crush); l = kotlin.math.round(l / q) * q; r = kotlin.math.round(r / q) * q }
            hpL += hpA * (l - hpL); hpR += hpA * (r - hpR)
            out[(off + i) * 2] = tanh(l - hpL)
            out[(off + i) * 2 + 1] = tanh(r - hpR)
        }
        rendered += n
    }

    private val ATTACK = 1 - exp(-1f / (0.004f * rate))
    private val RELEASE = 1 - exp(-1f / (0.2f * rate))

    /** Reads [buf], written up to [w], [delay] samples back, between samples. */
    private fun readFrac(buf: FloatArray, w: Int, delay: Float): Float {
        val p = w - delay
        val i = kotlin.math.floor(p).toInt()
        val f = p - i
        val a = buf[Math.floorMod(i, buf.size)]; val b = buf[Math.floorMod(i + 1, buf.size)]
        return a + (b - a) * f
    }

    companion object {
        const val BLOCK = 256
        const val MAX_VOICES = 48
    }
}

/** An RBJ biquad filter. */
internal class Biquad {
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f; private var a1 = 0f; private var a2 = 0f
    private var x1 = 0f; private var x2 = 0f; private var y1 = 0f; private var y2 = 0f

    private fun set(type: Int, f: Float, q: Float, rate: Int) {
        val w = 2 * PI * f.coerceIn(10f, rate * 0.45f) / rate
        val cw = cos(w).toFloat(); val alpha = (sin(w) / (2 * q)).toFloat()
        val a0 = 1 + alpha
        when (type) {
            0 -> { b0 = (1 - cw) / 2; b1 = 1 - cw; b2 = (1 - cw) / 2 }
            1 -> { b0 = (1 + cw) / 2; b1 = -(1 + cw); b2 = (1 + cw) / 2 }
            else -> { b0 = alpha; b1 = 0f; b2 = -alpha }
        }
        b0 /= a0; b1 /= a0; b2 /= a0; a1 = -2 * cw / a0; a2 = (1 - alpha) / a0
    }
    fun lowpass(f: Float, q: Float, rate: Int) = set(0, f, q, rate)
    fun highpass(f: Float, q: Float, rate: Int) = set(1, f, q, rate)
    fun bandpass(f: Float, q: Float, rate: Int) = set(2, f, q, rate)
    fun copy(o: Biquad) { b0 = o.b0; b1 = o.b1; b2 = o.b2; a1 = o.a1; a2 = o.a2 }
    fun process(x: Float): Float {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = if (abs(y) < 1e-20f) 0f else y
        return y1
    }
}

/** A Freeverb-style room: eight damped combs and four allpasses per side. */
internal class Room(rate: Int) {
    private val s = rate / 44100f
    private val combsL = COMBS.map { Comb((it * s).toInt()) }
    private val combsR = COMBS.map { Comb(((it + 23) * s).toInt()) }
    private val apsL = APS.map { Allpass((it * s).toInt()) }
    private val apsR = APS.map { Allpass(((it + 23) * s).toInt()) }
    var outL = 0f; private set
    var outR = 0f; private set
    /** How long the room rings (the combs' feedback) and how dark its tail gets. */
    @Volatile var size = 0.84f
    @Volatile var damp = 0.25f

    fun process(l: Float, r: Float) {
        val inp = (l + r) * 0.015f
        var a = 0f; var b = 0f
        val fb = size; val d = damp
        for (c in combsL) a += c.process(inp, fb, d)
        for (c in combsR) b += c.process(inp, fb, d)
        for (p in apsL) a = p.process(a)
        for (p in apsR) b = p.process(b)
        outL = a * 1.5f; outR = b * 1.5f
    }

    private class Comb(n: Int) {
        private val buf = FloatArray(maxOf(1, n)); private var i = 0; private var store = 0f
        fun process(x: Float, fb: Float, damp: Float): Float {
            val y = buf[i]
            store = y * (1 - damp) + store * damp
            buf[i] = x + store * fb
            i = (i + 1) % buf.size
            return y
        }
    }
    private class Allpass(n: Int) {
        private val buf = FloatArray(maxOf(1, n)); private var i = 0
        fun process(x: Float): Float {
            val b = buf[i]
            buf[i] = x + b * 0.5f
            i = (i + 1) % buf.size
            return b - x
        }
    }

    companion object {
        private val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
        private val APS = intArrayOf(556, 441, 341, 225)
    }
}

/** One sounding note. Returns false from [render] once it has died away. */
internal abstract class Voice(protected val rate: Int, pan: Float, private var wait: Int) {
    private val gl: Float
    private val gr: Float
    protected var t = 0   // samples since the note began
    init {
        val x = ((pan.coerceIn(-1f, 1f) + 1) / 2) * (PI.toFloat() / 2)
        gl = cos(x); gr = sin(x)
    }

    /** How loud it was over its last block (a note yet to start counts as loudest). */
    var level = Float.MAX_VALUE; private set

    fun render(l: FloatArray, r: FloatArray, n: Int): Boolean {
        var i = 0
        if (wait > 0) { val w = min(wait, n); wait -= w; i = w; if (wait > 0) return true }
        var peak = 0f
        while (i < n) {
            val s = next()
            l[i] += s * gl; r[i] += s * gr
            peak = max(peak, abs(s))
            t++; i++
        }
        level = peak
        return t < length
    }

    protected abstract val length: Int
    protected abstract fun next(): Float

    /** An envelope: a quick rise over [atk] s to [peak], then an exponential fall to silence over [dec] s. */
    protected class Env(val peak: Float, atk: Float, dec: Float, rate: Int) {
        private val a = maxOf(1, (atk * rate).toInt())
        private val k = exp(-9.21f / (dec * rate))
        private var v = peak
        val length = a + (dec * rate).toInt()
        fun at(t: Int): Float = if (t < a) peak * t / a else { val y = v; v *= k; y }
    }

    companion object {
        private val TABLE = FloatArray(4097) { sin(2 * PI * it / 4096).toFloat() }
        /** sin(2π·[p]) for a phase in cycles. */
        fun sine(p: Double): Float {
            val x = (p - kotlin.math.floor(p)) * 4096
            val i = x.toInt()
            val f = (x - i).toFloat()
            return TABLE[i] + (TABLE[i + 1] - TABLE[i]) * f
        }
        fun tri(p: Double): Float { val x = p - kotlin.math.floor(p); return (4 * abs(x - 0.5) - 1).toFloat() }
        private var seed = 0x2545F491
        fun noise(): Float { seed = seed xor (seed shl 13); seed = seed xor (seed ushr 17); seed = seed xor (seed shl 5); return seed / 2147483648f }

        fun of(n: Note, rate: Int, wait: Int): Voice = when (n.inst) {
            Inst.GLASS -> Partials(n, rate, wait, listOf(P(1.0, 1f, 0.004f, 1f), P(2.76, 0.18f, 0.003f, 0.35f)))
            Inst.MARIMBA -> Partials(n, rate, wait, listOf(P(1.0, 1f, 0.003f, 1f), P(4.0, 0.35f, 0.002f, min(0.09f, n.decay * 0.3f) / n.decay)))
            Inst.KALIMBA -> Partials(n, rate, wait, listOf(P(1.0, 1f, 0.003f, 1f), P(5.4, 0.25f, 0.002f, 0.15f), P(2.0, 0.12f, 0.002f, 0.5f, tri = true)))
            Inst.FELT -> Felt(n, rate, wait)
            Inst.PLUCK -> Pluck(n, rate, wait)
            Inst.TICK -> Noise(n, rate, wait, hat = false)
            Inst.HAT -> Noise(n, rate, wait, hat = true)
            Inst.BELL -> Bell(n, rate, wait)
            Inst.KNOCK -> Knock(n, rate, wait)
            Inst.SHAKER -> Shaker(n, rate, wait)
            Inst.CLAP -> Clap(n, rate, wait)
            Inst.SNARE -> Snare(n, rate, wait)
            Inst.DRUM -> Drum(n, rate, wait)
            // a wood block: two hard partials, gone within a tenth of a second or so
            Inst.BLOCK -> Partials(n, rate, wait, min(0.15f, n.decay).let { d ->
                listOf(P(1.0, 1f, 0.0005f, d / n.decay), P(2.7, 0.45f, 0.0005f, d * 0.5f / n.decay))
            })
            // a cowbell: two clanging triangle partials a fifth-ish apart
            Inst.COWBELL -> Partials(n, rate, wait, min(0.5f, n.decay).let { d ->
                listOf(P(1.0, 0.8f, 0.001f, d / n.decay, tri = true), P(1.48, 0.8f, 0.001f, d / n.decay, tri = true), P(2.9, 0.2f, 0.001f, d * 0.3f / n.decay))
            })
            Inst.KICK -> Thump(n, rate, wait, lo = 40f, hi = 100f, drop = 3.5, sweep = 0.035f, ring = 0.08f..0.7f, click = 0.5f, slap = 0f, drive = 1.5f, gain = 2f)
            Inst.BOOM -> Thump(n, rate, wait, lo = 30f, hi = 80f, drop = 1.6, sweep = 0.05f, ring = 0.3f..2.5f, click = 0.15f, slap = 0f, drive = 2.2f, gain = 1.8f)
            Inst.TOM -> Thump(n, rate, wait, lo = 80f, hi = 330f, drop = 1.5, sweep = 0.05f, ring = 0.1f..1.2f, click = 0.3f, slap = 0.15f, drive = 1f, gain = 1.6f)
            Inst.TAIKO -> Thump(n, rate, wait, lo = 50f, hi = 140f, drop = 2.0, sweep = 0.08f, ring = 0.2f..1.6f, click = 0.2f, slap = 0.5f, drive = 1.3f, gain = 2f, slapHz = 700f)
            Inst.CONGA -> Thump(n, rate, wait, lo = 180f, hi = 440f, drop = 1.3, sweep = 0.02f, ring = 0.08f..0.6f, click = 0.2f, slap = 0.35f, drive = 1f, gain = 1.4f, slapHz = 1200f)
            Inst.BONGO -> Thump(n, rate, wait, lo = 300f, hi = 700f, drop = 1.3, sweep = 0.015f, ring = 0.05f..0.35f, click = 0.25f, slap = 0.4f, drive = 1f, gain = 1.3f, slapHz = 2000f)
            Inst.CAJON -> Thump(n, rate, wait, lo = 60f, hi = 140f, drop = 2.0, sweep = 0.03f, ring = 0.08f..0.5f, click = 0.3f, slap = 0.6f, drive = 1.2f, gain = 1.8f, slapHz = 2600f, rattle = true)
            // a log drum: a warm wooden tone with a hollow overtone, folded into its range
            Inst.LOG -> Partials(Note(n.inst, fold(n.freq, 150f, 600f), n.gain, n.pan, n.decay, n.delay), rate, wait, min(0.6f, n.decay).let { d ->
                listOf(P(1.0, 1f, 0.001f, d / n.decay), P(2.9, 0.3f, 0.001f, d * 0.25f / n.decay), P(0.5, 0.25f, 0.002f, d * 0.6f / n.decay))
            })
            Inst.RIM -> Rim(n, rate, wait)
            Inst.RIDE -> Metal(n, rate, wait, crash = false)
            Inst.CRASH -> Metal(n, rate, wait, crash = true)
        }

        /** [f] moved by octaves into [lo]..[hi] (an octave wide or more). */
        fun fold(f: Float, lo: Float, hi: Float): Float { var x = f.coerceAtLeast(1f); while (x < lo) x *= 2; while (x > hi) x /= 2; return x }
    }

    /**
     * A drum: a sine body that falls [drop]× to its pitch over [sweep] s (folded into [lo]..[hi]), rounded by [drive],
     * a [click] of noise on the hit, and a [slap] of band-passed noise at [slapHz] (with [rattle], a snare-wire buzz).
     */
    private class Thump(
        n: Note, rate: Int, wait: Int, lo: Float, hi: Float, private val drop: Double, sweep: Float, ring: ClosedFloatingPointRange<Float>,
        private val click: Float, slap: Float, private val drive: Float, gain: Float, slapHz: Float = 900f, rattle: Boolean = false,
    ) : Voice(rate, n.pan, wait) {
        private val f = fold(n.freq, lo, hi).toDouble()
        private var ph = 0.0
        private val sw = sweep.toDouble() * rate
        private val body = Env(n.gain * gain, 0.001f, n.decay.coerceIn(ring.start, ring.endInclusive), rate)
        private val hit = (0.004f * rate).toInt()
        private val bp = Biquad().apply { bandpass(slapHz, if (rattle) 0.9f else 1.6f, rate) }
        private val slapEnv = Env(n.gain * slap * 2f, 0.001f, if (rattle) 0.12f else 0.04f, rate)
        private val norm = tanh(drive)
        override val length = max(body.length, slapEnv.length)
        override fun next(): Float {
            ph += f * drop.pow(1 - min(1.0, t / sw)) / rate
            var s = if (t < body.length) tanh(sine(ph) * drive) / norm * body.at(t) else 0f
            if (t < hit) s += noise() * click * n0 * (1 - t.toFloat() / hit)
            if (t < slapEnv.length) s += bp.process(noise()) * slapEnv.at(t)
            return s
        }
        private val n0 = n.gain
    }

    /** A rimshot: a hard, short crack of high mid noise over a ringing ping. */
    private class Rim(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val bp = Biquad().apply { bandpass(1800f, 4f, rate) }
        private val env = Env(n.gain * 3f, 0.0005f, n.decay.coerceIn(0.02f, 0.08f), rate)
        private val ping = Env(n.gain * 0.5f, 0.0005f, n.decay.coerceIn(0.03f, 0.12f), rate)
        private var ph = 0.0
        override val length = max(env.length, ping.length)
        override fun next(): Float {
            ph += 1700.0 / rate
            return (if (t < env.length) bp.process(noise()) * env.at(t) else 0f) + (if (t < ping.length) tri(ph) * ping.at(t) else 0f)
        }
    }

    /**
     * A cymbal: six square waves at clangorous ratios, high-passed, with noise; a ride pings and rings on, a crash
     * washes in a little later and longer.
     */
    private class Metal(n: Note, rate: Int, wait: Int, crash: Boolean) : Voice(rate, n.pan, wait) {
        private val base = fold(n.freq, 250f, 500f).toDouble()
        private val steps = RATIOS.map { base * it / rate }.toDoubleArray()
        private val phase = DoubleArray(RATIOS.size)
        private val hp = Biquad().apply { highpass(if (crash) 4000f else 6000f, 0.7f, rate) }
        private val env = Env(n.gain * (if (crash) 1.4f else 0.9f), if (crash) 0.004f else 0.001f, n.decay.coerceIn(if (crash) 0.6f else 0.3f, if (crash) 3.5f else 2.2f), rate)
        private val wash = if (crash) 0.7f else 0.2f
        override val length = env.length
        override fun next(): Float {
            var m = 0f
            for (j in steps.indices) { m += if (phase[j] - kotlin.math.floor(phase[j]) < 0.5) 1f else -1f; phase[j] += steps[j] }
            return hp.process(m / 6f * (1 - wash) + noise() * wash) * env.at(t)
        }
        companion object { val RATIOS = doubleArrayOf(2.0, 3.0, 4.16, 5.43, 6.79, 8.21) }
    }

    /** A partial: [ratio] × the note's frequency, at [gain] of its peak, with its own attack and a share of its ring. */
    class P(val ratio: Double, val gain: Float, val atk: Float, val decay: Float, val tri: Boolean = false)

    private class Partials(n: Note, rate: Int, wait: Int, ps: List<P>) : Voice(rate, n.pan, wait) {
        private val steps = DoubleArray(ps.size) { n.freq * ps[it].ratio / rate }
        private val phase = DoubleArray(ps.size)
        private val tri = BooleanArray(ps.size) { ps[it].tri }
        private val envs = ps.map { Env(n.gain * it.gain, it.atk, n.decay * it.decay, rate) }
        override val length = envs.maxOf { it.length }
        override fun next(): Float {
            var s = 0f
            for (j in steps.indices) {
                if (t < envs[j].length) s += (if (tri[j]) tri(phase[j]) else sine(phase[j])) * envs[j].at(t)
                phase[j] += steps[j]
            }
            return s
        }
    }

    private class Felt(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val step = n.freq.toDouble() / rate
        private var ph = 0.0
        private val a = 1 - exp(-2 * PI.toFloat() * n.freq * 2.5f / rate)
        private var y = 0f
        private val env = Env(n.gain * 1.2f, 0.018f, n.decay, rate)
        override val length = env.length
        override fun next(): Float { y += (tri(ph) - y) * a; ph += step; return y * env.at(t) }
    }

    private class Pluck(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val f = n.freq
        private val dt = f / rate
        private var ph = 0.0
        private val lp = Biquad()
        private val sweep = n.decay * 0.5f * rate
        private val env = Env(n.gain * 0.7f, 0.003f, n.decay, rate)
        override val length = env.length
        override fun next(): Float {
            if (t % 32 == 0) lp.lowpass(f * 7f * (1.1f / 7f).pow(min(1f, t / sweep)), 1.2f, rate)
            // a band-limited sawtooth (polyBLEP)
            var s = (2 * ph - 1).toFloat()
            val x = ph.toFloat(); val d = dt
            if (x < d) { val u = x / d; s -= u + u - u * u - 1 } else if (x > 1 - d) { val u = (x - 1) / d; s -= u * u + u + u + 1 }
            ph += dt; if (ph >= 1) ph -= 1
            return lp.process(s) * env.at(t)
        }
    }

    private class Noise(n: Note, rate: Int, wait: Int, hat: Boolean) : Voice(rate, n.pan, wait) {
        private val bp = Biquad().apply { if (hat) highpass(7000f, 0.707f, rate) else bandpass(min(n.freq * 4, 9000f), 9f, rate) }
        private val env = if (hat) Env(n.gain * 0.9f, 0.001f, (n.decay * 0.15f).coerceIn(0.025f, 0.09f), rate)
            else Env(n.gain * 3f, 0.001f, max(0.02f, n.decay), rate)
        override val length = env.length
        override fun next() = bp.process(noise()) * env.at(t)
    }

    private class Bell(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val f = n.freq.toDouble()
        private var cp = 0.0
        private var mp = 0.0
        private val fall = n.decay * 0.6 * rate
        private val env = Env(n.gain, 0.003f, n.decay, rate)
        override val length = env.length
        override fun next(): Float {
            val dev = f * 1.6 * (0.05 / 1.6).pow(min(1.0, t / fall))
            mp += f * 3.5 / rate
            cp += (f + dev * sine(mp)) / rate
            return sine(cp) * env.at(t)
        }
    }

    /** A shaker: bright noise with a soft rise and a short fall. */
    private class Shaker(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val bp = Biquad().apply { bandpass(6500f, 1.2f, rate) }
        private val env = Env(n.gain * 2.2f, 0.015f, n.decay.coerceIn(0.04f, 0.35f), rate)
        override val length = env.length
        override fun next() = bp.process(noise()) * env.at(t)
    }

    /** A hand clap: three quick bursts of mid noise, then a short tail. */
    private class Clap(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val bp = Biquad().apply { bandpass(1300f, 1.4f, rate) }
        private val gap = (0.011f * rate).toInt()
        private val burst = (0.006f * rate).toInt()
        private val env = Env(n.gain * 3f, 0.001f, n.decay.coerceIn(0.05f, 0.4f), rate)
        override val length = 2 * gap + env.length
        override fun next(): Float {
            val x = bp.process(noise())
            if (t < 2 * gap) { val k = t % gap; return if (k < burst) x * n0 * (1 - k.toFloat() / burst) else 0f }
            return x * env.at(t - 2 * gap)
        }
        private val n0 = n.gain * 2.5f
    }

    /** A snare: a noise rattle over a short tone at the note's pitch (kept under 400 Hz). */
    private class Snare(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val hp = Biquad().apply { highpass(1800f, 0.7f, rate) }
        private val f = n.freq.let { var x = it; while (x > 400f) x /= 2; x }.toDouble()
        private var ph = 0.0
        private val rattle = Env(n.gain * 1.6f, 0.001f, n.decay.coerceIn(0.06f, 0.4f), rate)
        private val body = Env(n.gain * 0.9f, 0.001f, 0.07f, rate)
        override val length = max(rattle.length, body.length)
        override fun next(): Float {
            ph += f / rate
            val b = if (t < body.length) sine(ph) * body.at(t) else 0f
            return hp.process(noise()) * rattle.at(t) + b
        }
    }

    /** A drum (a tom): a thump that falls to the note's pitch, with a click on top. */
    private class Drum(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val f = n.freq.toDouble()
        private var ph = 0.0
        private val sweep = 0.06 * rate
        private val env = Env(n.gain * 1.6f, 0.001f, n.decay.coerceIn(0.08f, 1.5f), rate)
        private val click = (0.003f * rate).toInt()
        override val length = env.length
        override fun next(): Float {
            ph += f * 1.8.pow(1 - min(1.0, t / sweep)) / rate
            val c = if (t < click) noise() * 0.4f * (1 - t.toFloat() / click) else 0f
            return (sine(ph) + c) * env.at(t)
        }
    }

    private class Knock(n: Note, rate: Int, wait: Int) : Voice(rate, n.pan, wait) {
        private val f = n.freq.toDouble()
        private var ph = 0.0
        private val sweep = 0.035 * rate
        private val env = Env(n.gain * 1.3f, 0.002f, n.decay, rate)
        override val length = env.length
        override fun next(): Float {
            ph += f * 2.2.pow(1 - min(1.0, t / sweep)) / rate
            return sine(ph) * env.at(t)
        }
    }
}
