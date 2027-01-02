package app.bliss.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import okhttp3.HttpUrl

/**
 * On which networks the forwarder was the faster way, for a week. So the first request on a known network takes it at
 * once, and so does a closed app that a notification wakes, which has no time to measure. Networks are kept as
 * digests only.
 */
internal class RouteMemory(private val store: Store, private val origin: HttpUrl, private val now: () -> Long = System::currentTimeMillis,
                           private val describe: () -> String?) {
    interface Store {
        fun all(): Map<String, String>
        fun put(key: String, value: String)
        fun remove(keys: Collection<String>)
    }

    private val prefix = origin.toString().digest() + "|"

    /** The network the phone is on, or null when there is none to recognise. */
    fun network(): String? = runCatching { describe() }.getOrNull()?.let { prefix + it.digest() }

    fun recall(): HttpUrl? {
        val (time, address) = store.all()[network() ?: return null]?.split(' ', limit = 2)?.takeIf { it.size == 2 } ?: return null
        val age = now() - (time.toLongOrNull() ?: return null)
        return NearRoute.address(address).takeIf { age in 0 until KEEP && it != origin }
    }

    /** [network] is where it was measured: the phone may have moved on since. */
    fun keep(near: HttpUrl, network: String?) {
        if (network == null || network != network()) return
        // The server names one forwarder; an earlier address isn't its own any more.
        val old = store.all().filter { (key, value) ->
            key.startsWith(prefix) && (value.substringAfter(' ') != near.toString() || now() - (value.substringBefore(' ').toLongOrNull() ?: 0L) !in 0 until KEEP)
        }
        if (old.isNotEmpty()) store.remove(old.keys)
        store.put(network, "${now()} $near")
    }

    fun forget() { network()?.let { store.remove(listOf(it)) } }
    /** The server doesn't name a forwarder any more. */
    fun forgetAll() { store.all().keys.filter { it.startsWith(prefix) }.takeIf { it.isNotEmpty() }?.let(store::remove) }

    companion object {
        const val KEEP = 7 * 24 * 3600_000L

        /** The way to take for [origin] from here: the remembered one on a known network. */
        fun way(context: Context, origin: HttpUrl): NearRoute.Way {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences("routes", 0)
            return NearRoute.Way(RouteMemory(object : Store {
                override fun all() = prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()
                override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
                override fun remove(keys: Collection<String>) { prefs.edit().apply { keys.forEach(::remove) }.apply() }
            }, origin) { describe(app) }).resume()
        }

        /** What tells one network from another without a permission: the mobile operator, or a Wi-Fi's router and DNS. */
        private fun describe(context: Context): String? {
            val networks = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val active = networks.activeNetwork ?: return null
            val kind = networks.getNetworkCapabilities(active) ?: return null
            val vpn = if (kind.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "vpn " else ""
            if (kind.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                val phone = context.getSystemService(TelephonyManager::class.java) ?: return null
                val data = SubscriptionManager.getDefaultDataSubscriptionId()
                val line = if (data == SubscriptionManager.INVALID_SUBSCRIPTION_ID) phone else phone.createForSubscriptionId(data)
                return line.networkOperator?.takeIf { it.isNotBlank() }?.let { "${vpn}mobile $it" }
            }
            val links = networks.getLinkProperties(active) ?: return null
            val router = links.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway?.hostAddress }.sorted()
            val dns = links.dnsServers.mapNotNull { it.hostAddress }.sorted()
            return if (router.isEmpty() && dns.isEmpty()) null else "${vpn}other $router $dns ${links.domains.orEmpty()}"
        }
    }
}
