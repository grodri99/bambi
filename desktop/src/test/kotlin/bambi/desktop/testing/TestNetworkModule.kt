package bambi.desktop.testing

import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.network.api.AllDebridApi
import com.shieldstream.tv.network.api.RealDebridApi
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.network.api.TorrentioApi
import dagger.Module
import dagger.Provides
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import javax.inject.Singleton

/** NetworkModule con el cliente HTTP inyectado: las pruebas lo hacen fallar o apuntar a un servidor local. */
@Module
class TestNetworkModule(private val client: OkHttpClient) {
    @Provides @Singleton fun json(): Json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    @Provides @Singleton fun client(): OkHttpClient = client
    @Provides @Singleton fun allDebrid(c: OkHttpClient, j: Json): AllDebridApi = retrofit("https://api.alldebrid.com/", c, j).create(AllDebridApi::class.java)
    @Provides @Singleton fun realDebrid(c: OkHttpClient, j: Json): RealDebridApi = retrofit("https://api.real-debrid.com/", c, j).create(RealDebridApi::class.java)
    @Provides @Singleton fun torrentio(c: OkHttpClient, j: Json): TorrentioApi = retrofit("https://torrentio.strem.fun/", c, j).create(TorrentioApi::class.java)
    @Provides @Singleton fun tmdb(c: OkHttpClient, j: Json): TmdbApi {
        val withLang = c.newBuilder().addInterceptor { chain ->
            val url = chain.request().url.newBuilder().addQueryParameter("language", Lang.current.tmdb).build()
            chain.proceed(chain.request().newBuilder().url(url).build())
        }.build()
        return retrofit("https://api.themoviedb.org/", withLang, j).create(TmdbApi::class.java)
    }

    private fun retrofit(base: String, c: OkHttpClient, j: Json) = Retrofit.Builder().baseUrl(base).client(c)
        .addConverterFactory(j.asConverterFactory("application/json".toMediaType())).build()
}
