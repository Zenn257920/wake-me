package app.wakeme.offline;

import org.junit.Test;
import static org.junit.Assert.*;

public class ZoneTest {
    @Test public void coordinates() {
        assertTrue(Zone.valid(0,0));
        assertTrue(Zone.valid(-90,180));
        assertFalse(Zone.valid(Double.NaN,0));
        assertFalse(Zone.valid(91,0));
        assertFalse(Zone.valid(1,-181));
    }
    @Test public void entryBoundary() {
        for(int radius : new int[]{300,500,1000,2000}) {
            assertFalse(Zone.inside(radius+1,radius,100,5));
            assertTrue(Zone.inside(radius,radius,100,5));
            assertTrue(Zone.inside(0,radius,100,5));
        }
    }
    @Test public void ignoreBadFixes() {
        assertFalse(Zone.inside(5,500,15001,5));
        assertFalse(Zone.inside(5,500,-1,5));
        assertFalse(Zone.inside(5,500,0,0));
        assertFalse(Zone.inside(-1,500,0,5));
    }
    @Test public void roughFixRingsWhenCertain() {
        // ±150 m fix at the stop: certain inside a 1 km zone, not a 300 m one
        // unless the whole accuracy circle fits.
        assertTrue(Zone.inside(0,1000,0,150));
        assertTrue(Zone.inside(100,300,0,150));
        assertFalse(Zone.inside(200,300,0,150));
        assertFalse(Zone.inside(5,500,0,600));
    }
}
