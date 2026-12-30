package com.wy.diary

import android.app.Application
import coil.Coil
import com.wy.diary.util.ImageLoaderFactory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class DiaryApplication : Application() {
    
    @Inject lateinit var snapshots: com.wy.diary.sync.LocalSnapshots
    @Inject lateinit var journalSync: com.wy.diary.sync.JournalSync

    override fun onCreate() {
        super.onCreate()
        
        // 初始化Coil图片加载器
        Coil.setImageLoader(ImageLoaderFactory.getInstance(this))
        
        snapshots.schedule()
        journalSync.periodic()
        journalSync.monitor()
    }
}
