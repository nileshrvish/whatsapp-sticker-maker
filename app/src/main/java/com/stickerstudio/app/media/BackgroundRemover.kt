package com.stickerstudio.app.media

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import java.util.concurrent.TimeUnit

/** On-device subject cut-out using ML Kit Subject Segmentation (model downloaded by Play services). */
object BackgroundRemover {
    private val segmenter by lazy {
        SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundBitmap().build()
        )
    }

    /** Blocking – call from a background thread. */
    fun removeSync(bitmap: Bitmap): Bitmap {
        val result = Tasks.await(segmenter.process(InputImage.fromBitmap(bitmap, 0)), 90, TimeUnit.SECONDS)
        return result.foregroundBitmap ?: throw IllegalStateException("No subject found in the image")
    }
}
