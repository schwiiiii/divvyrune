package com.schwii.divvyrune.sound

import com.schwii.divvyrune.engine.Cycle
import com.schwii.divvyrune.engine.LEVELS
import com.schwii.divvyrune.engine.Sim
import com.schwii.divvyrune.engine.StackSim
import com.schwii.divvyrune.engine.Traffic
import com.schwii.divvyrune.engine.buildGraph
import com.schwii.divvyrune.engine.decodeGrid
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataOutputStream
import java.io.File
import kotlin.random.Random

/**
 * The labs' sound: plays each build in a lab's JSON (as `gradle :solver:beltLab` writes it) through the game's own
 * Score and Synth, tick by tick as live play would at the default speed, and saves an MP3 beside the JSON for every
 * build and rule (ffmpeg encodes). Runs only when asked:
 * `DIVVYRUNE_LAB=path/to/belt-lab.json gradle :app:testDebugUnitTest --tests '*LabSound*'`.
 */
class LabSound {
    @Test fun render() {
        val path = System.getenv("DIVVYRUNE_LAB")
        assumeTrue("set DIVVYRUNE_LAB to a lab's JSON", !path.isNullOrBlank())
        val json = File(path!!)
        val root = Json.parseToJsonElement(json.readText()).jsonObject
        val tps = root["ticksPerSecond"]!!.jsonPrimitive.int
        val rate = 44100
        for (lv in root["levels"]!!.jsonArray.map { it.jsonObject }) {
            val num = lv["num"]!!.jsonPrimitive.int
            val level = LEVELS[num - 1]
            for (b in lv["builds"]!!.jsonArray.map { it.jsonObject }) {
                val graph = buildGraph(decodeGrid(b["code"]!!.jsonPrimitive.content).tiles!!, level)
                for ((model, mv) in b["models"]!!.jsonObject) {
                    val m = mv.jsonObject
                    val run = m["run"]!!.jsonObject
                    val loop = run["loop"]!!.jsonPrimitive.int
                    val cycle = if (loop > 0) Cycle(run["start"]!!.jsonPrimitive.int, loop) else null
                    val ticks = m["ticks"]!!.jsonArray.size
                    val sim: Traffic = if (model == "today") Sim(graph, level) else StackSim(graph, level, queue = model == "queue")
                    val step: () -> Unit = { if (sim is Sim) sim.step() else (sim as StackSim).step() }
                    val score = Score(Random(num * 31 + model.hashCode()))
                    val synth = Synth(rate)
                    val frames = rate / tps
                    val tail = 3 * rate   // let the last notes ring out
                    val pcm = FloatArray((ticks * frames + tail) * 2)
                    val buf = FloatArray(frames * 2)
                    for (t in 0 until ticks) {
                        step()
                        // every way out is right on paper: the game would play this build as solved
                        synth.play(score.tick(sim, graph, level, cycle, num, LEVELS.size, { true }, wire = false, tickSeconds = 1f / tps), score.mix)
                        synth.render(buf, frames)
                        buf.copyInto(pcm, t * frames * 2)
                    }
                    val rest = FloatArray(tail * 2)
                    synth.steer(score.mix); synth.render(rest, tail)
                    rest.copyInto(pcm, ticks * frames * 2)
                    val mp3 = File(json.parentFile, m["audio"]!!.jsonPrimitive.content).also { it.parentFile.mkdirs() }
                    val wav = File(mp3.path.removeSuffix(".mp3") + ".wav")
                    writeWav(wav, pcm, rate)
                    val p = ProcessBuilder("ffmpeg", "-y", "-loglevel", "error", "-i", wav.path, "-codec:a", "libmp3lame", "-b:a", "80k", mp3.path)
                        .redirectErrorStream(true).start()
                    val out = p.inputStream.bufferedReader().readText()
                    check(p.waitFor() == 0) { out }
                    wav.delete()
                    println("$num ${b["label"]!!.jsonPrimitive.content} $model: ${mp3.length() / 1024} KB")
                }
            }
        }
    }

    private fun writeWav(f: File, pcm: FloatArray, rate: Int) {
        DataOutputStream(f.outputStream().buffered()).use { o ->
            fun le32(v: Int) { o.write(v and 255); o.write(v shr 8 and 255); o.write(v shr 16 and 255); o.write(v shr 24 and 255) }
            fun le16(v: Int) { o.write(v and 255); o.write(v shr 8 and 255) }
            o.writeBytes("RIFF"); le32(36 + pcm.size * 2); o.writeBytes("WAVEfmt "); le32(16); le16(1); le16(2)
            le32(rate); le32(rate * 4); le16(4); le16(16); o.writeBytes("data"); le32(pcm.size * 2)
            for (x in pcm) le16((x.coerceIn(-1f, 1f) * 32767).toInt())
        }
    }
}
