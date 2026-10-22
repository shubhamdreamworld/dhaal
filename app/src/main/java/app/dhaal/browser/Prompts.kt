package app.dhaal.browser

import android.content.Context
import android.net.Uri
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/** Something a web page or the engine is waiting on the user for; the UI shows it as a sheet. */
sealed interface PendingPrompt {
    fun cancel()

    class Alert(val title: String?, val message: String?, private val prompt: PromptDelegate.AlertPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun ok() = result.complete(prompt.dismiss())
        override fun cancel() = ok()
    }

    class Confirm(val title: String?, val message: String?, private val prompt: PromptDelegate.ButtonPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun answer(yes: Boolean) = result.complete(prompt.confirm(if (yes) PromptDelegate.ButtonPrompt.Type.POSITIVE else PromptDelegate.ButtonPrompt.Type.NEGATIVE))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    class Text(val title: String?, val message: String?, val default: String, private val prompt: PromptDelegate.TextPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun answer(text: String) = result.complete(prompt.confirm(text))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    class Auth(val host: String, val message: String?, private val prompt: PromptDelegate.AuthPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun answer(user: String, pass: String) = result.complete(prompt.confirm(user, pass))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** HTML <select> lists and menus. */
    class Choice(val title: String?, val multiple: Boolean, val items: List<ChoiceItem>, private val prompt: PromptDelegate.ChoicePrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun pick(ids: List<String>) = result.complete(if (multiple) prompt.confirm(ids.toTypedArray()) else prompt.confirm(ids.first()))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    /** <input type="file">: the Activity opens Android's file picker. */
    class File(val mimeTypes: List<String>, val multiple: Boolean, private val prompt: PromptDelegate.FilePrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun pick(context: Context, uris: List<Uri>) = result.complete(
            when {
                uris.isEmpty() -> prompt.dismiss()
                multiple -> prompt.confirm(context, uris.toTypedArray())
                else -> prompt.confirm(context, uris.first())
            },
        )
        override fun cancel() = result.complete(prompt.dismiss())
    }

    class DateTime(val type: Int, val value: String?, private val prompt: PromptDelegate.DateTimePrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun answer(v: String) = result.complete(prompt.confirm(v))
        override fun cancel() = result.complete(prompt.dismiss())
    }

    class LeavePage(private val prompt: PromptDelegate.BeforeUnloadPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun answer(leave: Boolean) = result.complete(prompt.confirm(if (leave) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        override fun cancel() = answer(false)
    }

    class Repost(private val prompt: PromptDelegate.RepostConfirmPrompt, private val result: GeckoResult<PromptResponse>) : PendingPrompt {
        fun answer(resend: Boolean) = result.complete(prompt.confirm(if (resend) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
        override fun cancel() = answer(false)
    }

    /** A site asks for location, notifications, camera/mic, DRM playback... */
    class Permission(val host: String, val what: String, private val onAnswer: (Boolean) -> Unit) : PendingPrompt {
        fun answer(allow: Boolean) = onAnswer(allow)
        override fun cancel() = onAnswer(false)
    }

    /** Long-press on a link or image. */
    class LinkMenu(val link: String?, val src: String?, val title: String?, val type: Int) : PendingPrompt {
        override fun cancel() {}
    }
}

data class ChoiceItem(val id: String, val label: String, val selected: Boolean, val enabled: Boolean, val separator: Boolean)

class Prompts(private val vm: BrowserViewModel) : PromptDelegate {
    private fun <T : PendingPrompt> show(p: T) { vm.prompts.add(p) }

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also { show(PendingPrompt.Alert(prompt.title, prompt.message, prompt, it)) }

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also { show(PendingPrompt.Confirm(prompt.title, prompt.message, prompt, it)) }

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also { show(PendingPrompt.Text(prompt.title, prompt.message, prompt.defaultValue.orEmpty(), prompt, it)) }

    override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also { show(PendingPrompt.Auth(prompt.authOptions.uri.orEmpty(), prompt.message, prompt, it)) }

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
        return GeckoResult<PromptResponse>().also {
            show(PendingPrompt.Choice(prompt.title, prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE, items, prompt, it))
        }
    }

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also {
            show(PendingPrompt.File(prompt.mimeTypes?.toList().orEmpty(), prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE, prompt, it))
        }

    override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also { show(PendingPrompt.DateTime(prompt.type, prompt.defaultValue, prompt, it)) }

    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also { show(PendingPrompt.LeavePage(prompt, it)) }

    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt): GeckoResult<PromptResponse> =
        GeckoResult<PromptResponse>().also { show(PendingPrompt.Repost(prompt, it)) }

    /** Pop-ups not started by a tap are blocked (uBlock Origin also removes pop-under ads). */
    override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt): GeckoResult<PromptResponse> {
        vm.events.tryEmit(BrowserEvent.Message("Pop-up blocked"))
        return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
    }
}

class Permissions(private val vm: BrowserViewModel) : PermissionDelegate {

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
        vm.prompts.add(
            PendingPrompt.Permission(host, what) { allow ->
                result.complete(if (allow) PermissionDelegate.ContentPermission.VALUE_ALLOW else PermissionDelegate.ContentPermission.VALUE_DENY)
            },
        )
        return result
    }

    /** The engine needs an Android runtime permission (camera, mic, location) first. */
    override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: PermissionDelegate.Callback) {
        if (permissions.isNullOrEmpty()) { callback.grant(); return }
        vm.events.tryEmit(BrowserEvent.AndroidPermissions(permissions.map { it }.toTypedArray()) { ok -> if (ok) callback.grant() else callback.reject() })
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
        vm.prompts.add(
            PendingPrompt.Permission(host, what) { allow ->
                if (allow) callback.grant(video?.firstOrNull(), audio?.firstOrNull()) else callback.reject()
            },
        )
    }
}
