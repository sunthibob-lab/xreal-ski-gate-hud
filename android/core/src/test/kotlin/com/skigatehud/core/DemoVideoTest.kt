package com.skigatehud.core

import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * Renders a scripted demo run frame by frame (opt-in: -Pdemo or -Ddemo.dir=...).
 * Encode with: ffmpeg -framerate 30 -i build/demo/frame_%05d.png -pix_fmt yuv420p demo.mp4
 */
class DemoVideoTest {
    @Test fun renderDemoRun() {
        val dirName = System.getProperty("demo.dir") ?: return // skipped in normal test runs
        val dir = File(dirName).apply { mkdirs() }
        val fps = 30; val dt = 1.0 / fps
        val r = PreviewRenderer()
        var n = 0; var clock = 0.0
        fun frame(s: RunSession, notice: String? = null) {
            ImageIO.write(r.render(s.snapshot(), clock, notice), "png", File(dir, "frame_%05d.png".format(n++)))
        }
        fun hold(s: RunSession, seconds: Double, notice: String? = null) {
            repeat((seconds * fps).toInt()) { s.update(dt); clock += dt; frame(s, notice) }
        }

        val s = RunSession(CourseLevel.BEGINNER).apply { autoSteer = true }
        hold(s, 2.0, "SIMULATION ONLY\nUse while stationary")
        hold(s, 1.0)
        s.start()
        var t = 0.0
        while (s.status != RunStatus.FINISHED) {
            if (t in 5.0..5.0 + dt) { s.adjustSpeed(5.0); s.adjustSpeed(5.0) } // SPEED + twice → 35 km/h
            if (t in 12.0..12.0 + dt) s.pause()
            if (t in 13.5..13.5 + dt) s.start()
            s.update(dt); clock += dt; t += dt
            frame(s, if (s.status == RunStatus.PAUSED) "PAUSED" else null)
        }
        hold(s, 2.5, "FINISH  " + HudFormat.time(s.elapsedSeconds))

        s.selectLevel(CourseLevel.ADVANCED)
        hold(s, 1.5, "ADVANCED COURSE")
        s.start()
        t = 0.0
        while (t < 14.0 && s.status != RunStatus.FINISHED) { s.update(dt); clock += dt; t += dt; frame(s) }
        println("Rendered $n frames to $dir")
    }
}
