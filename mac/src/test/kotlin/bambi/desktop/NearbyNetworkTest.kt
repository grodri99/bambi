package bambi.desktop

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import bambi.desktop.di.DesktopModule
import bambi.desktop.secrets.InMemorySecretStore
import bambi.desktop.testing.DaggerDemoComponent
import bambi.desktop.testing.TestNetworkModule
import com.shieldstream.tv.domain.Handoff
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.settings.nearby.HomeKeys
import com.shieldstream.tv.settings.nearby.NearbyPeer
import com.shieldstream.tv.settings.nearby.toDto
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.*

/**
 * El Mac se anuncia de verdad en la red y otro equipo lo encuentra y le pasa una película. Necesita red local con
 * multidifusión, así que solo corre con -Pcaptures=<carpeta>.
 */
class NearbyNetworkTest {
    @Test fun another_device_finds_this_mac_and_hands_over_a_film() {
        assumeTrue(System.getProperty("bambi.captures") != null)
        val root = Files.createTempDirectory("bambi-nearby").toFile()
        val graph = DaggerDemoComponent.builder()
            .desktopModule(DesktopModule(Context(File(root, "d"), File(root, "c")), InMemorySecretStore(mapOf("rd_token" to HOME))))
            .testNetworkModule(TestNetworkModule(OkHttpClient())).build()
        val nsd = NsdManager()
        val found = LinkedBlockingQueue<NsdServiceInfo>()
        val lost = LinkedBlockingQueue<String>()
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) { found += info }
            override fun onServiceLost(info: NsdServiceInfo) { lost += info.serviceName }
        }
        try {
            nsd.discoverServices("_bambitv._tcp.", NsdManager.PROTOCOL_DNS_SD, discovery)
            graph.nearby().setVisible(true)
            // Puede haber teles de verdad en la red: vale la que esté en este mismo equipo.
            val own = InetAddress.getAllByName(InetAddress.getLocalHost().hostName).map { it.hostAddress }.toSet() +
                java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.map { it.hostAddress }
            var mine: Pair<NsdServiceInfo, String>? = null
            val end = System.currentTimeMillis() + 25_000
            while (mine == null && System.currentTimeMillis() < end) {
                val info = found.poll(1, TimeUnit.SECONDS) ?: continue
                val resolved = LinkedBlockingQueue<NsdServiceInfo>()
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                    override fun onServiceResolved(info: NsdServiceInfo) { resolved += info }
                })
                val r = resolved.poll(6, TimeUnit.SECONDS) ?: continue
                val said = assertNotNull(r.attributes["ip"], "el anuncio lleva la dirección").toString(Charsets.US_ASCII)
                if (said in own) mine = r to said
            }
            val (info, address) = assertNotNull(mine, "no se encontró este Mac en la red")
            assertTrue(info.hostAddresses.any { it.hostAddress == address }, "se anuncia en ${info.hostAddresses} pero dice $address")

            val peer = NearbyPeer(address, info.port)
            assertEquals(NearbyPeer.Hello.Stranger, peer.hello(HomeKeys(listOf("clave-inventada-de-otra-casa"))))
            val hello = assertIs<NearbyPeer.Hello.Known>(peer.hello(HomeKeys(listOf(HOME))))
            assertEquals("FREE", hello.state)
            assertTrue(hello.name.isNotBlank())

            val film = runBlocking { graph.catalog().getItem(MediaType.MOVIE, "1")!! }
            val code = peer.send(Handoff(film, "movie:1", film.title, null, emptyList(), null, 61_000, 5_400_000, from = "Salón").toDto())
            assertEquals(200, code)
            val received = assertNotNull(graph.nearby().incoming.value)
            assertEquals(listOf<Any>("movie:1", 61_000L, "Salón"), listOf(received.progressKey, received.positionMs, received.from))

            // Al minimizar la ventana deja de verse.
            graph.nearby().setVisible(false)
            var gone = false
            while (!gone) gone = (lost.poll(10, TimeUnit.SECONDS) ?: break) == info.serviceName
            assertTrue(gone, "sigue anunciado tras minimizar")
        } finally {
            graph.nearby().setVisible(false)
            nsd.stopServiceDiscovery(discovery)
            root.deleteRecursively()
        }
    }

    private companion object {
        /** Inventada: las teles de una casa se reconocen por usar la misma clave (de 16 letras o más). */
        const val HOME = "clave-inventada-de-esta-casa"
    }
}
