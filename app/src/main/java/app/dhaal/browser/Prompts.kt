package app.dhaal.browser

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.webkit.MimeTypeMap
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/** Something a web page or the engine is waiting on the user for; the UI shows it as a sheet. */
sealed class PendingPrompt {
    /** The page that asks: only the one on the screen gets to show its question. */
    var from: GeckoSession? = null

    abstract fun cancel()

    /** alert(), confirm() and prompt(). A page that keeps them coming can be told to stop. */
    sealed class Says(val title: String?, val message: String?) : PendingPrompt() {
        var nags = false
        var hush: () -> Unit = {}
    }

    class Alert(title: String?, message: String?, private val prompt: PromptDelegate.AlertPrompt, private val result: GeckoResult<PromptResponse>) : Says(title, message) {
        fun ok() = result.complete(prompt.dismiss())
        override fun cancel() = ok()
    }

    class Confirm(title: String?, message: String?, private val prompt: PromptDelegate.ButtonPrompt, private val result: GeckoResult<PromptResponse>) : Says(title, message) {
        fun answer(yes: Boolean) = result.complete(prompt.confirm(if (yes) PromptDelegate.ButtonPrompt.Type.POSITIVE else PromptDelegate.ButtonPrompt.Type.NEGATIVE))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    class Text(title: String?, message: String?, val default: String, private val prompt: PromptDelegate.TextPrompt, private val result: GeckoResult<PromptResponse>) : Says(title, message) {
        fun answer(text: String) = result.complete(prompt.confirm(text))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    class Auth(val host: String, val message: String?, private val prompt: PromptDelegate.AuthPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun answer(user: String, pass: String) = result.complete(prompt.confirm(user, pass))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** HTML <select> lists and menus. */
    class Choice(val title: String?, val multiple: Boolean, val items: List<ChoiceItem>, private val prompt: PromptDelegate.ChoicePrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun pick(ids: List<String>) = result.complete(if (multiple) prompt.confirm(ids.toTypedArray()) else prompt.confirm(ids.first()))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** <input type="file">, answered by [app.dhaal.ui.FileChooser]. [types] are MIME types; none = any file. */
    class File(val types: List<String>, val multiple: Boolean, val folder: Boolean, val camera: Boolean, private val prompt: PromptDelegate.FilePrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        /** The page takes [kind] ("image", "video"). */
        fun takes(kind: String) = types.isEmpty() || types.any { it == "*/*" || it.startsWith("$kind/") }
        /** The page takes nothing but photos and videos. */
        val mediaOnly = types.isNotEmpty() && types.all { it.startsWith("image/") || it.startsWith("video/") }
        fun pick(context: Context, uris: List<Uri>) = result.complete(
            when {
                uris.isEmpty() -> prompt.dismiss()
                multiple -> prompt.confirm(context, uris.toTypedArray())
                else -> prompt.confirm(context, uris.first())
            },
        )
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** A whole folder was chosen: the engine asks once more before the page gets every file in it. */
    class Folder(val name: String, private val prompt: PromptDelegate.FolderUploadPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun answer(yes: Boolean) = result.complete(prompt.confirm(if (yes) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        override fun cancel() = answer(false)
    }

    /** <input type="date">, "time", "datetime-local", "month" and "week". */
    class DateTime(val type: Int, val value: String?, val min: String?, val max: String?, private val prompt: PromptDelegate.DateTimePrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        /** Empty = the field is cleared. */
        fun answer(v: String) = result.complete(prompt.confirm(v))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** <input type="color">; [offered] are the colours the page suggests. */
    class Color(val value: String, val offered: List<String>, private val prompt: PromptDelegate.ColorPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun pick(hex: String) = result.complete(prompt.confirm(hex))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** The page's own Share button (navigator.share): Android's Share sheet. */
    class Share(val title: String?, val text: String?, val uri: String?, private val prompt: PromptDelegate.SharePrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun done(ok: Boolean) = result.complete(prompt.confirm(if (ok) PromptDelegate.SharePrompt.Result.SUCCESS else PromptDelegate.SharePrompt.Result.FAILURE))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** A window nobody tapped for: it stays shut unless the user opens it. */
    class Popup(val uri: String?, private val prompt: PromptDelegate.PopupPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun open() = result.complete(prompt.confirm(AllowOrDeny.ALLOW))
        override fun cancel() = result.complete(prompt.confirm(AllowOrDeny.DENY))
    }

    class LeavePage(private val prompt: PromptDelegate.BeforeUnloadPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun answer(leave: Boolean) = result.complete(prompt.confirm(if (leave) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        override fun cancel() = answer(false)
    }

    class Repost(private val prompt: PromptDelegate.RepostConfirmPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt() {
        fun answer(resend: Boolean) = result.complete(prompt.confirm(if (resend) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        override fun cancel() = answer(false)
    }

    /**
     * A site asks for location, notifications, camera/mic, DRM playback... With more than one of
     * [cameras], one is chosen. Answered with null when it was only swiped away: no, but ask again.
     */
    class Permission(val host: String, val what: String, val note: String? = null, val cameras: List<String> = emptyList(), val camera: Int = 0, private val onAnswer: (Boolean?, Int) -> Unit) : PendingPrompt() {
        fun answer(allow: Boolean, camera: Int = this.camera) = onAnswer(allow, camera)
        override fun cancel() = onAnswer(null, 0)
    }

    /** Saving [name] would let it install a program: asked first. */
    class SaveApp(val name: String, val host: String, val go: () -> Unit, private val drop: () -> Unit) : PendingPrompt() {
        override fun cancel() = drop()
    }

    /** The page has been busy for a long time and answers nothing. */
    class Slow(val host: String, private val answer: (stop: Boolean) -> Unit) : PendingPrompt() {
        private var said = false
        fun say(stop: Boolean) { if (!said) { said = true; answer(stop) } }
        override fun cancel() = say(false)
    }

    /** Long-press on a link or image. */
    class LinkMenu(val link: String?, val src: String?, val title: String?, val type: Int) : PendingPrompt() {
        override fun cancel() {}
    }
}

data class ChoiceItem(val id: String, val label: String, val selected: Boolean, val enabled: Boolean, val separator: Boolean)

/**
 * What one page asks through the engine (each session has its own). [show] puts a question on the
 * screen; [gone] takes it down when the page itself went away or gave up on it.
 */
class Prompts(private val show: (PendingPrompt) -> Unit, private val gone: (PendingPrompt) -> Unit) : PromptDelegate {
    private var boxes = 0
    private var hushed = false

    /** Another page: whatever the last one was told doesn't hold for it. */
    fun newPage() { boxes = 0; hushed = false }

    private fun ask(session: GeckoSession, prompt: PromptDelegate.BasePrompt, make: (GeckoResult<PromptResponse>) -> PendingPrompt): GeckoResult<PromptResponse> {
        val result = GeckoResult<PromptResponse>()
        val p = make(result)
        p.from = session
        val shown = SystemClock.elapsedRealtime()
        prompt.setDelegate(object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(prompt: PromptDelegate.BasePrompt) {
                // A date field inside a <label> gets one tap twice: the engine opens the picker and
                // closes it in the same moment. The answer still counts, so the picker stays.
                if (p is PendingPrompt.DateTime && SystemClock.elapsedRealtime() - shown < 400) return
                gone(p)
            }
        })
        show(p)
        return result
    }

    /** Message boxes: from the third on a page has put up, it can be told to stop. */
    private fun says(session: GeckoSession, prompt: PromptDelegate.BasePrompt, make: (GeckoResult<PromptResponse>) -> PendingPrompt.Says): GeckoResult<PromptResponse> {
        if (hushed) return GeckoResult.fromValue(prompt.dismiss())
        boxes++
        return ask(session, prompt) { r -> make(r).apply { nags = boxes > 2; hush = { hushed = true } } }
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt) =
        says(session, prompt) { PendingPrompt.Alert(prompt.title, prompt.message, prompt, it) }

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt) =
        says(session, prompt) { PendingPrompt.Confirm(prompt.title, prompt.message, prompt, it) }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt) =
        says(session, prompt) { PendingPrompt.Text(prompt.title, prompt.message, prompt.defaultValue.orEmpty(), prompt, it) }

    override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt) =
        ask(session, prompt) { PendingPrompt.Auth(prompt.authOptions.uri.orEmpty(), prompt.message, prompt, it) }

    override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt): GeckoResult<PromptResponse> {
        val items = mutableListOf<ChoiceItem>()
        fun flatten(choices: Array<out PromptDelegate.ChoicePrompt.Choice>) {
            for (c in choices) {
                if (c.items != null) {
                    items += ChoiceItem(c.id, c.label, false, false, separator = true)
                    flatten(c.items!!)
                } else {
                    items += ChoiceItem(c.id, c.label, c.selected, !c.disabled, c.separator)
                }
            }
        }
        flatten(prompt.choices)
        return ask(session, prompt) { PendingPrompt.Choice(prompt.title, prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE, items, prompt, it) }
    }

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt) = ask(session, prompt) {
        PendingPrompt.File(
            mimeTypes(prompt.mimeTypes?.toList().orEmpty()), prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE,
            folder = prompt.type == PromptDelegate.FilePrompt.Type.FOLDER, camera = prompt.capture != PromptDelegate.FilePrompt.Capture.NONE, prompt, it,
        )
    }

    override fun onFolderUploadPrompt(session: GeckoSession, prompt: PromptDelegate.FolderUploadPrompt) =
        ask(session, prompt) { PendingPrompt.Folder(prompt.directoryName.orEmpty(), prompt, it) }

    override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt) =
        ask(session, prompt) { PendingPrompt.DateTime(prompt.type, prompt.defaultValue, prompt.minValue, prompt.maxValue, prompt, it) }

    override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt) =
        ask(session, prompt) { PendingPrompt.Color(prompt.defaultValue.orEmpty(), prompt.predefinedValues?.toList().orEmpty(), prompt, it) }

    override fun onSharePrompt(session: GeckoSession, prompt: PromptDelegate.SharePrompt) =
        ask(session, prompt) { PendingPrompt.Share(prompt.title, prompt.text, prompt.uri, prompt, it) }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt) =
        ask(session, prompt) { PendingPrompt.LeavePage(prompt, it) }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt) =
        ask(session, prompt) { PendingPrompt.Repost(prompt, it) }

    /** Pop-ups not started by a tap wait behind a small note (uBlock Origin also removes pop-under ads). */
    override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt) =
        ask(session, prompt) { PendingPrompt.Popup(prompt.targetUri, prompt, it) }

    companion object {
        /** What <input accept> says, as MIME types: Android's picker doesn't know endings such as ".pdf". */
        fun mimeTypes(accept: List<String>, ofEnding: (String) -> String? = { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }): List<String> {
            val all = accept.flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                .map { if (it.startsWith(".")) ofEnding(it.drop(1)) else it.takeIf { "/" in it } }
            // One Android has no type for: any file, or the right one couldn't be chosen.
            return if (null in all) emptyList() else all.filterNotNull().distinct()
        }
    }
}

class Permissions(private val vm: BrowserViewModel) : PermissionDelegate {
    /** The place question that was just allowed; Android may still say no to it. */
    private var place: PermissionDelegate.ContentPermission? = null

    override fun onContentPermissionRequest(session: GeckoSession, perm: PermissionDelegate.ContentPermission): GeckoResult<Int> {
        val host = runCatching { Uri.parse(perm.uri).host }.getOrNull().orEmpty()
        val what = when (perm.permission) {
            PermissionDelegate.PERMISSION_GEOLOCATION -> "know your location"
            PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "send you notifications"
            PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "store data permanently on this phone"
            PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "play protected (DRM) video"
            PermissionDelegate.PERMISSION_XR -> "use virtual reality"
            // Muted autoplay is fine; videos with sound wait for a tap.
            PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> return GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_ALLOW)
            PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> return GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_DENY)
            // Cross-site cookie access requests are refused (tracking).
            PermissionDelegate.PERMISSION_STORAGE_ACCESS -> return GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_DENY)
            else -> return GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_DENY)
        }
        val result = GeckoResult<Int>()
        val note = if (perm.permission == PermissionDelegate.PERMISSION_GEOLOCATION && vm.vpn.enabled) "The VPN hides your address from this site. Your location would tell it where you are." else null
        // What is answered here the engine keeps for this site, for good. So only a real Block is
        // one: swiped away, or refused by Android, it is forgotten and asked again next time.
        fun answer(yes: Boolean?) = result.complete(
            when (yes) {
                true -> PermissionDelegate.ContentPermission.VALUE_ALLOW
                false -> PermissionDelegate.ContentPermission.VALUE_DENY
                null -> SitePermissions.FORGET
            },
        )
        fun ask() = vm.prompts.add(
            PendingPrompt.Permission(host, what, note) { allow, _ ->
                if (allow == true && perm.permission == PermissionDelegate.PERMISSION_GEOLOCATION) place = perm
                // Android 13 on asks once more whether Dhaal may notify at all.
                if (allow == true && perm.permission == PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION && android.os.Build.VERSION.SDK_INT >= 33) {
                    vm.events.tryEmit(BrowserEvent.AndroidPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS)) { ok -> answer(if (ok) true else null) })
                } else answer(allow)
            }.apply { from = session },
        )
        // The engine asks every time and leaves it to the browser to look up what was said before.
        vm.runtime.storageController.getPermissions(perm.uri, perm.contextId, perm.privateMode).accept({ saved ->
            when (saved?.firstOrNull { it.permission == perm.permission }?.value) {
                PermissionDelegate.ContentPermission.VALUE_ALLOW -> { if (perm.permission == PermissionDelegate.PERMISSION_GEOLOCATION) place = perm; answer(true) }
                PermissionDelegate.ContentPermission.VALUE_DENY -> answer(false)
                else -> ask()
            }
        }, { ask() })
        return result
    }

    /** The engine needs an Android runtime permission (camera, mic, location) first. */
    override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: PermissionDelegate.Callback) {
        if (permissions.isNullOrEmpty()) { callback.grant(); return }
        // Android 12 on wants both kinds of location in one question, and lets the user give only the rough one.
        val ask = permissions.flatMap { if (it == Manifest.permission.ACCESS_FINE_LOCATION) listOf(it, Manifest.permission.ACCESS_COARSE_LOCATION) else listOf(it) }
        vm.events.tryEmit(BrowserEvent.AndroidPermissions(ask.distinct().toTypedArray()) { ok ->
            if (ok) callback.grant() else {
                callback.reject()
                // The engine now notes "blocked" for the site, though the user had allowed it.
                place?.takeIf { Manifest.permission.ACCESS_FINE_LOCATION in permissions }?.let { p ->
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ vm.runtime.storageController.setPermission(p, SitePermissions.FORGET) }, 500)
                }
            }
        })
    }

    override fun onMediaPermissionRequest(
        session: GeckoSession,
        uri: String,
        video: Array<out PermissionDelegate.MediaSource>?,
        audio: Array<out PermissionDelegate.MediaSource>?,
        callback: PermissionDelegate.MediaCallback,
    ) {
        val host = runCatching { Uri.parse(uri).host }.getOrNull().orEmpty()
        val what = when {
            video != null && audio != null -> "use your camera and microphone"
            video != null -> "use your camera"
            else -> "use your microphone"
        }
        // The engine puts the one the page wants first; a page that doesn't care gets the back one,
        // which is wrong for a call (camera and microphone together).
        val cameras = video.orEmpty().map { v -> v to if ("front" in v.name.orEmpty().lowercase()) "Front camera" else "Back camera" }.distinctBy { it.second }
        val first = if (audio != null) cameras.indexOfFirst { it.second == "Front camera" }.coerceAtLeast(0) else 0
        vm.prompts.add(
            PendingPrompt.Permission(host, what, cameras = cameras.map { it.second }, camera = first) { allow, camera ->
                if (allow == true) callback.grant(cameras.getOrNull(camera)?.first, audio?.firstOrNull()) else callback.reject()
            }.apply { from = session },
        )
    }
}
