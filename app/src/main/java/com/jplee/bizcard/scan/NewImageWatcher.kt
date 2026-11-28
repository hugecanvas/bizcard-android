package com.jplee.bizcard.scan

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * 앱이 화면에 떠 있는 동안(ProcessLifecycleOwner ON_START ~ ON_STOP) MediaStore 이미지 변경을 지켜보다가
 * 2초 동안 잠잠해지면 [onNewImages]를 불러요.
 * 저장소 권한이 없어 알림이 오지 않을 수도 있어요. 이 경우에도 화면 복귀/주기 스캔으로 보완되므로 실패는 무시해요.
 */
internal class NewImageWatcher(
    context: Context,
    private val onNewImages: () -> Unit,
) : DefaultLifecycleObserver {

    private val resolver = context.applicationContext.contentResolver
    private val handler = Handler(Looper.getMainLooper())
    private val trigger = Runnable {
        try {
            onNewImages()
        } catch (e: Exception) {
            Log.w(TAG, "새 이미지 스캔 요청 실패", e)
        }
    }
    private var observer: ContentObserver? = null

    /** 메인 스레드에서 ProcessLifecycleOwner에 등록해요. 어느 스레드에서 불러도 돼요. */
    fun attach() {
        handler.post {
            try {
                ProcessLifecycleOwner.get().lifecycle.addObserver(this)
            } catch (e: Exception) {
                Log.w(TAG, "앱 수명주기 관찰 등록 실패", e)
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (observer != null) return
        val contentObserver = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(trigger)
                handler.postDelayed(trigger, DEBOUNCE_MS)
            }
        }
        try {
            resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, contentObserver)
            observer = contentObserver
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore 변경 관찰 등록 실패", e)
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        handler.removeCallbacks(trigger)
        observer?.let { registered ->
            try {
                resolver.unregisterContentObserver(registered)
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore 변경 관찰 해제 실패", e)
            }
        }
        observer = null
    }

    private companion object {
        const val TAG = "BizCardScan"
        const val DEBOUNCE_MS = 2_000L
    }
}
