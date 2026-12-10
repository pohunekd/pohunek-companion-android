package dev.pohunek.companion.hosts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * The local network permission: from Android 17 the platform drops this app's traffic to an address it counts as local, which covers
 * both the owner's LAN and the NetBird overlay, until the owner grants it.
 */
object LocalNetworkPermission {
    /** The permission is declared and enforced from this API level; below it the platform blocks nothing and cannot be asked. */
    val enforced: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN

    /** True while the platform lets this app open local connections: nothing is blocked below Android 17, or the owner granted it. */
    fun granted(context: Context): Boolean =
        !enforced ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
}
