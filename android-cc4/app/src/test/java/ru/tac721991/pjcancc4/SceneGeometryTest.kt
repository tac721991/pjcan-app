package ru.tac721991.pjcancc4

import org.junit.Assert.*
import org.junit.Test

class SceneGeometryTest {
    @Test fun physicalViewportPreservesAspectAndFits() {
        for((w,h) in listOf(2000 to 950,1850 to 950,1800 to 770,1280 to 600,1000 to 500,1024 to 600)) {
            val g=SceneGeometry.forWindow(w,h)
            assertTrue(g.offsetX>=-.02f && g.offsetY>=-.02f)
            assertTrue(g.scale*SceneGeometry.WIDTH<=w+.02f)
            assertTrue(g.scale*g.height<=h+.02f)
            assertTrue(g.height in 419.99f..560.01f)
        }
    }
    @Test fun paletteInterpolatesAndClamps() {
        assertEquals(0xff438bff.toInt(),AirflowPalette.color(16.0))
        assertEquals(0xffff5d50.toInt(),AirflowPalette.color(29.0))
        assertEquals(AirflowPalette.color(29.0),AirflowPalette.color(40.0))
        assertNotEquals(AirflowPalette.color(22.0),AirflowPalette.color(23.0))
        assertNotEquals(AirflowPalette.color(16.0),AirflowPalette.color(29.0))
        assertEquals(AirflowPalette.color(null),AirflowPalette.color(Double.NaN))
    }
    @Test fun setpointUsesActualReportedUnits() {
        val state=VisualTelemetry()
        val f=Protocol.Reading.Climate(true,true,true,false,true,false,false,false,false,true,false,false,true,4,77.0)
        state.reading(Protocol.Query.CLIMATE,f)
        assertEquals(25.0,state.setpointCelsius!!,0.001)
        state.reading(Protocol.Query.CLIMATE,f.copy(ambient=true))
        assertNull(state.setpointCelsius)
        state.reading(Protocol.Query.CLIMATE,f.copy(fahrenheit=false))
        assertNull(state.setpointCelsius)
        state.reading(Protocol.Query.CLIMATE,f.copy(fahrenheit=false,celsius=true,temperature=22.0))
        assertEquals(22.0,state.setpointCelsius!!,0.001)
    }
    @Test fun cabinRetainsAllVentAnchorsAndWheelClearance(){
        for(footer in listOf(358f,390f,438f,498f)){
            val r=CabinLayout.fit(footer,2006,784)
            val w=r.right-r.left;val h=r.bottom-r.top
            assertEquals(2006f/784f,w/h,.001f)
            assertTrue(r.left+.168f*w>165f)
            assertTrue(r.left+.831f*w<1000f)
            assertTrue(r.top+.95f*h<=footer+.01f)
        }
        assertTrue(CabinLayout.DRIVER_FEET_Y>.67f)
    }
    @Test fun tachometerClampsOnlyTheVisualScale(){
        assertEquals(0f,TachometerScale.fraction(0f)!!,.0001f)
        assertEquals(.1f,TachometerScale.fraction(800f)!!,.0001f)
        assertEquals(.5f,TachometerScale.fraction(4000f)!!,.0001f)
        assertEquals(1f,TachometerScale.fraction(9000f)!!,.0001f)
        assertNull(TachometerScale.fraction(null))
        assertNull(TachometerScale.fraction(-1f))
        assertNull(TachometerScale.fraction(Float.NaN))
    }
}
