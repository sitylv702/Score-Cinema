package com.niteowltv.player

import android.os.Build
import android.view.View
import androidx.media3.ui.PlayerView

/** Keep system focus paint off the video plane. Leave custom borders on the host.
 * Media3 supplies the surface, color metadata and decoder fallback. Never relabel
 * transfer or range, request an HDR window, or transform frames in the view layer. */
object PictureOutput {
    fun guard(view:View){
        if(Build.VERSION.SDK_INT>=26){
            view.setDefaultFocusHighlightEnabled(false)
            if(view is PlayerView)view.videoSurfaceView?.setDefaultFocusHighlightEnabled(false)
        }
    }
}
