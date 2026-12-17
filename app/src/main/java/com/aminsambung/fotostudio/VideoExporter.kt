package com.aminsambung.fotostudio

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File

object VideoFx {
    /**
     * Efek video. [pre] = stabilisasi/konsistensi eksposur (dijalankan paling awal),
     * [post] = LUT (setelah koreksi warna manual).
     */
    fun build(
        s: EditState,
        pre: List<Effect> = emptyList(),
        post: List<Effect> = emptyList()
    ): List<Effect> {
        val f = Filters.byId(s.filterId)
        val fi = if (f.id == "none") 0f else s.filterIntensity / 100f
        fun p(k: String) = s.a(k) / 100f
        val list = ArrayList<Effect>()
        list.addAll(pre)

        val bright = (p("exposure") * 0.5f + p("brightness") * 0.3f + f.brightness * fi).coerceIn(-1f, 1f)
        if (bright != 0f) list.add(Brightness(bright))

        val contrast = (p("contrast") + f.contrast * fi).coerceIn(-1f, 1f)
        if (contrast != 0f) list.add(Contrast(contrast))

        val gray = if (f.gray) fi else 0f
        val satFactor = (1f + p("saturation") + f.sat * fi).coerceAtLeast(0f) * (1f - gray)
        val satAdj = ((satFactor - 1f) * 100f).coerceIn(-100f, 100f)
        if (satAdj != 0f) list.add(HslAdjustment.Builder().adjustSaturation(satAdj).build())

        val warmth = p("warmth") + f.warmth * fi
        val tint = p("tint") + f.tint * fi
        if (warmth != 0f || tint != 0f) {
            list.add(
                RgbAdjustment.Builder()
                    .setRedScale((1f + warmth * 0.15f).coerceAtLeast(0f))
                    .setGreenScale((1f - tint * 0.1f).coerceAtLeast(0f))
                    .setBlueScale((1f - warmth * 0.15f).coerceAtLeast(0f))
                    .build()
            )
        }
        list.addAll(post)

        val rot = s.rotation % 4
        if (rot != 0 || s.flipH) {
            list.add(
                ScaleAndRotateTransformation.Builder()
                    .setScale(if (s.flipH) -1f else 1f, 1f)
                    .setRotationDegrees(((4 - rot) % 4) * 90f)
                    .build()
            )
        }
        val ratio = Aspects.ratio(s.aspect)
        if (ratio != null) {
            list.add(Presentation.createForAspectRatio(ratio, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
        }
        return list
    }
}

object VideoExporter {
    fun export(
        ctx: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        s: EditState,
        speed: Float,
        mute: Boolean,
        pre: List<Effect>,
        post: List<Effect>,
        codec: String,
        bitrate: Int,
        onProgress: (Int) -> Unit,
        onResult: (Result<Uri?>) -> Unit
    ) {
        val handler = Handler(Looper.getMainLooper())
        val out = File(ctx.cacheDir, "export_${System.currentTimeMillis()}.mp4")

        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(startMs)
            .setEndPositionMs(endMs)
            .build()
        val mediaItem = MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping).build()

        val videoEffects = ArrayList<Effect>(VideoFx.build(s, pre, post))
        val audioProcessors = ArrayList<AudioProcessor>()
        if (speed != 1f) {
            videoEffects.add(SpeedChangeEffect(speed))
            audioProcessors.add(SonicAudioProcessor().apply { setSpeed(speed) })
        }
        val edited = EditedMediaItem.Builder(mediaItem)
            .setRemoveAudio(mute)
            .setEffects(Effects(audioProcessors, videoEffects))
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(ctx)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
            .build()

        var finished = false
        val transformer = Transformer.Builder(ctx)
            .setEncoderFactory(encoderFactory)
            .setVideoMimeType(if (codec == "h265") MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    Thread {
                        val res = try {
                            Result.success(Storage.saveVideo(ctx, out))
                        } catch (e: Throwable) {
                            Result.failure(e)
                        }
                        out.delete()
                        handler.post { onResult(res) }
                    }.start()
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    finished = true
                    out.delete()
                    onResult(Result.failure(exportException))
                }
            })
            .build()

        transformer.start(edited, out.absolutePath)

        val holder = ProgressHolder()
        val poll = object : Runnable {
            override fun run() {
                if (finished) return
                if (transformer.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    onProgress(holder.progress)
                }
                handler.postDelayed(this, 300)
            }
        }
        handler.post(poll)
    }
}
