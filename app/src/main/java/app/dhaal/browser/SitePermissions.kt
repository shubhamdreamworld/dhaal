package app.dhaal.browser

import kotlinx.coroutines.suspendCancellableCoroutine
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import kotlin.coroutines.resume

/** What a site may do on this phone, as the engine keeps it: one [ContentPermission] per site and kind. */
object SitePermissions {
    /** The kinds Dhaal asks about, in the order they are shown. */
    val asked = listOf(
        PermissionDelegate.PERMISSION_GEOLOCATION,
        PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION,
        PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
        PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
        PermissionDelegate.PERMISSION_XR,
    )

    /** Neither allowed nor blocked: the engine drops its note about the site altogether. */
    const val FORGET = 0

    fun name(kind: Int) = when (kind) {
        PermissionDelegate.PERMISSION_GEOLOCATION -> "Location"
        PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "Notifications"
        PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "Permanent storage"
        PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "Protected video (DRM)"
        PermissionDelegate.PERMISSION_XR -> "Virtual reality"
        PermissionDelegate.PERMISSION_TRACKING -> "Ad and tracker protection"
        else -> "Other"
    }

    /** What the site of [address] was allowed or refused. */
    suspend fun of(engine: GeckoRuntime, address: String, private: Boolean): List<ContentPermission> =
        engine.storageController.getPermissions(address, private).answer().orEmpty().filter { answered(it) }.sortedBy { asked.indexOf(it.permission) }

    /** Every site with an answer, and the ones protection was turned off for. */
    suspend fun all(engine: GeckoRuntime): List<ContentPermission> =
        engine.storageController.allPermissions.answer().orEmpty()
            .filter { it.uri.startsWith("http") && !it.privateMode && (answered(it) || it.permission == PermissionDelegate.PERMISSION_TRACKING && it.value == ContentPermission.VALUE_ALLOW) }

    private fun answered(p: ContentPermission) = p.permission in asked && (p.value == ContentPermission.VALUE_ALLOW || p.value == ContentPermission.VALUE_DENY)
}

/** What the engine answers, or null when it couldn't. */
suspend fun <T> GeckoResult<T>.answer(): T? = suspendCancellableCoroutine { c ->
    accept({ if (c.isActive) c.resume(it) }, { if (c.isActive) c.resume(null) })
}
