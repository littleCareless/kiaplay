package com.shilapi.xcertplay.hud
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class) @Config(sdk=[29])
class KiaCatalogTest {
    @Test fun allPropertiesAndControlRegistrationMatchTheNewDictionary() {
        val app=RuntimeEnvironment.getApplication()
        val properties=KiaProtocolCatalog.properties(app)
        assertEquals(410,properties.size);assertEquals(410,properties.map { it.id }.toSet().size)
        assertEquals(255,properties.count { it.registered })
        for(feature in KiaVehicleControls.Feature.entries) {
            val property=properties.first {it.id==feature.property}
            assertTrue("${feature.name} must be registered",property.registered)
            assertEquals("TX",property.direction)
        }
        assertFalse(properties.first {it.id==557873154}.registered)
        assertTrue(KiaProtocolCatalog.report(app).contains("settings=304"))
    }
    @Test fun phoneBuildsExposeUnavailableRatherThanReportingVehicleCommandsAsSuccessful() {
        assertEquals(KiaVehicleControls.Status.UNSUPPORTED,KiaVehicleControls.execute(RuntimeEnvironment.getApplication(),
            KiaVehicleControls.command(KiaVehicleControls.Feature.AC,0,1)).status)
        assertTrue(KiaVehicleDiagnostics.report(RuntimeEnvironment.getApplication()).contains("Profile detected=false"))
    }
}
