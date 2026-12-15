package app.hamsafar.android.feature.calendar

import net.time4j.base.ResourceLoader
import java.io.InputStream
import java.net.URI
import java.util.ServiceLoader

/**
 * External [ResourceLoader] for Time4J on Android.
 *
 * time4j-base 5.9.3 refuses to initialize on Android with its standard
 * loader ("The module time4j-android is not active") and no matching
 * time4j-android artifact exists for 5.x. Time4J instead allows naming
 * an external loader class via the system property
 * `net.time4j.base.ResourceLoader`; its <clinit> instantiates it by
 * reflection, so this class must be public with a public no-arg
 * constructor and the property must be set before any Time4J class
 * initialization (see [CalendarConversions]).
 *
 * Semantics mirror Time4J's standard loader for the paths actually
 * exercised by Persian/Hijri conversion:
 * - `locate("base", anchor, "data/islamic_umalqura.data")` returns a
 *   `classpath:` URI carrying the resource path (third argument).
 * - `load(URI, ...)` resolves that path through the app classloader,
 *   which finds the `.data`/`.properties` resources packaged from the
 *   time4j-base jar at the APK root (e.g. `data/week.data`).
 * - `services(...)` delegates to [ServiceLoader]; an empty result is
 *   safe because callers such as Weekmodel fall back to built-in
 *   providers when no SPI service is registered.
 */
class AndroidTime4JResourceLoader : ResourceLoader() {

    override fun locate(path: String?, anchor: Class<*>?, suffix: String?): URI {
        val resource = (suffix ?: path ?: "").replace('\\', '/').trimStart('/')
        return URI(SCHEME, null, "/$resource", null)
    }

    override fun load(uri: URI?, useCaches: Boolean): InputStream? {
        val resource = uri?.path?.trimStart('/')?.takeIf { it.isNotEmpty() } ?: return null
        val loader = Thread.currentThread().contextClassLoader
            ?: javaClass.classLoader
            ?: ClassLoader.getSystemClassLoader()
        return loader.getResourceAsStream(resource)
    }

    override fun <S> services(service: Class<S>?): Iterable<S> {
        if (service == null) return emptyList()
        return try {
            ServiceLoader.load(service, javaClass.classLoader).toList()
        } catch (t: Throwable) {
            emptyList()
        }
    }

    private companion object {
        const val SCHEME = "classpath"
    }
}
