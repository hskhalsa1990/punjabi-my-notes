package com.hussein.startup

import android.annotation.TargetApi
import android.content.Intent
import android.service.quicksettings.TileService

// Quick Settings button that opens a new note
@TargetApi(24)
class NoteTile : TileService() {
    override fun onClick() {
        super.onClick()
        startActivityAndCollapse(Intent(this, ShareActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
