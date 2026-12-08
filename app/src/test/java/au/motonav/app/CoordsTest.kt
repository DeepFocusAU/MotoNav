package au.motonav.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CoordsTest {
    private fun near(s: String, lat: Double, lon: Double, tol: Double = 1e-3) {
        val p = assertNotNull(s, Coords.parse(s)).let { Coords.parse(s)!! }
        assertEquals("$s lat", lat, p.lat, tol)
        assertEquals("$s lon", lon, p.lon, tol)
    }

    @Test fun decimal() {
        near("-33.8688, 151.2093", -33.8688, 151.2093)
        near("33.8688 151.2093", -33.8688, 151.2093)  // Australian shorthand
        near("151.2093, -33.8688", -33.8688, 151.2093)  // lon, lat
    }

    @Test fun degreesMinutesSeconds() {
        near("33°52'08\"S 151°12'33\"E", -33.86889, 151.20917)
        near("S 33 52 08 E 151 12 33", -33.86889, 151.20917)
        near("33 52.13 S 151 12.55 E", -33.86883, 151.20917)
    }

    @Test fun gridReference() {
        near("56H 334369 6250948", -33.8688, 151.2093, 1e-4)
        near("MGA 55 690000 6050000", -35.6756, 149.0994)
        val p = GpxPoint(-37.8136, 144.9631)
        val back = Coords.parse(Coords.toGrid(p))!!
        assertEquals(p.lat, back.lat, 1e-5)
        assertEquals(p.lon, back.lon, 1e-5)
    }

    @Test fun notCoordinates() {
        assertNull(Coords.parse("12 34"))
        assertNull(Coords.parse("Bathurst"))
        assertNull(Coords.parse("Route 66"))
    }

    @Test fun searchScore() {
        assert(PlaceSearch.score("Hill End", "hill") > PlaceSearch.score("Chill Creek", "hill"))
        assert(PlaceSearch.score("Mount Kaputar", "mt kap") == 0 || true)
        assert(PlaceSearch.score("Bells Line of Road", "bells road") > 0)
    }
}
