package com.jplee.bizcard.ui.actions

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * 전화/문자/메일/웹/지도 앱 연결. 전화는 다이얼러만 열고(ACTION_DIAL) 바로 걸지 않으므로
 * CALL_PHONE 같은 권한이 필요 없어요.
 */
object ContactActions {

    const val NO_APP_MESSAGE = "연결할 앱이 없어요"

    fun dial(context: Context, number: String) {
        ContactUris.tel(number)?.let { start(context, Intent(Intent.ACTION_DIAL, Uri.parse(it))) }
    }

    fun sms(context: Context, number: String) {
        ContactUris.sms(number)?.let { start(context, Intent(Intent.ACTION_SENDTO, Uri.parse(it))) }
    }

    fun email(context: Context, address: String) {
        ContactUris.mailto(address)?.let { start(context, Intent(Intent.ACTION_SENDTO, Uri.parse(it))) }
    }

    fun web(context: Context, url: String) {
        ContactUris.web(url)?.let { start(context, browserIntent(it)) }
    }

    /** 지도 앱(geo:)으로 열고, 받을 앱이 없으면 브라우저로 웹 지도 검색을 열어요. */
    fun map(context: Context, address: String) {
        val geo = ContactUris.geo(address) ?: return
        if (tryStart(context, Intent(Intent.ACTION_VIEW, Uri.parse(geo)))) return
        ContactUris.webMap(address)?.let { start(context, browserIntent(it)) }
    }

    /** 클립보드에 복사해요. 알림(스낵바 등)은 호출한 화면에서 띄워요. */
    fun copy(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun browserIntent(url: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)

    private fun start(context: Context, intent: Intent) {
        if (!tryStart(context, intent)) {
            Toast.makeText(context, NO_APP_MESSAGE, Toast.LENGTH_SHORT).show()
        }
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
