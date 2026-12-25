package dev.blockagentspaces.world;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ObservatoryPlanTest {
    @Test void everyBlockStaysInsideTheFootprintTheSitePlannerClears() {
        Map<ObservatoryPlan.Cell, String> blocks = ObservatoryPlan.blocks(lamps(ObservatoryPlan.MAX_STATIONS), ObservatoryBlockNames.LAMP_IDLE);
        for (ObservatoryPlan.Cell cell : blocks.keySet()) {
            assertTrue(cell.x() >= 0 && cell.x() < ObservatoryPlan.WIDTH, cell.toString());
            assertTrue(cell.z() >= 0 && cell.z() < ObservatoryPlan.DEPTH, cell.toString());
            assertTrue(cell.y() >= 0 && cell.y() < ObservatoryPlan.HEIGHT, cell.toString());
        }
    }

    @Test void onlyTheModsOwnBlocksAreUsed() {
        Set<String> used = new HashSet<>(ObservatoryPlan.blocks(lamps(3), ObservatoryBlockNames.LAMP_WORKING).values());
        assertTrue(ObservatoryBlockNames.LIGHT.keySet().containsAll(used), used.toString());
    }

    @Test void stationsStandOnTheDeckApartFromEachOtherAndClearOfTheBoardAndEntrance() {
        List<ObservatoryPlan.Station> stations = ObservatoryPlan.stations();
        assertEquals(ObservatoryPlan.MAX_STATIONS, stations.size());
        for (ObservatoryPlan.Station station : stations) {
            assertTrue(ObservatoryPlan.onDeck(station.marker().x(), station.marker().z()), station.toString());
            boolean besideTheBoard = station.marker().x() > ObservatoryPlan.BOARD_MAX_X || station.marker().x() < ObservatoryPlan.BOARD_MIN_X;
            assertTrue(besideTheBoard || station.marker().z() > ObservatoryPlan.CENTER_Z, "a figure must not stand in front of the board: " + station);
            assertTrue(station.marker().z() < ObservatoryPlan.ENTRANCE_Z - 6, "the way in stays clear: " + station);
            assertTrue(Math.hypot(station.marker().x() - ObservatoryPlan.REVIEW_DESK.x(), station.marker().z() - ObservatoryPlan.REVIEW_DESK.z()) >= 3, "clear of the review desk: " + station);
            assertTrue(Math.hypot(station.marker().x() - ObservatoryPlan.SETUP_POST.x(), station.marker().z() - ObservatoryPlan.SETUP_POST.z()) >= 3, "clear of the setup post: " + station);
            for (ObservatoryPlan.Station other : stations) if (other != station)
                assertTrue(Math.hypot(station.marker().x() - other.marker().x(), station.marker().z() - other.marker().z()) >= 3, station + " crowds " + other);
        }
    }

    @Test void aSmallTeamStandsEitherSideOfTheBoardInViewFromTheEntrance() {
        List<ObservatoryPlan.Station> stations = ObservatoryPlan.stations();
        assertTrue(stations.get(0).marker().x() > ObservatoryPlan.CENTER_X);
        assertTrue(stations.get(1).marker().x() < ObservatoryPlan.CENTER_X);
        assertEquals(stations.get(0).marker().z(), stations.get(1).marker().z());
        assertTrue(stations.get(0).marker().z() < ObservatoryPlan.CENTER_Z, "the first two are at the far end, ahead of someone arriving");
        assertTrue(stations.get(11).marker().z() > stations.get(0).marker().z(), "later ones come towards the entrance");
    }

    @Test void everyAgentStandsOnItsOwnLamp() {
        Map<ObservatoryPlan.Cell, String> blocks = ObservatoryPlan.blocks(lamps(12), ObservatoryBlockNames.LAMP_WORKING);
        for (ObservatoryPlan.Station station : ObservatoryPlan.stations()) {
            assertEquals(ObservatoryBlockNames.LAMP_IDLE, blocks.get(station.lamp()));
            assertEquals(station.lamp().up(1), station.stand());
            assertNull(blocks.get(station.stand()), "nothing where the figure stands");
        }
        assertEquals(ObservatoryBlockNames.LAMP_WORKING, blocks.get(ObservatoryPlan.LEAD.lamp()));
    }

    @Test void figuresFaceTheCentre() {
        // Yaw 0 looks south. A station north-east of the centre must look south-west: a yaw between 0 and 90.
        ObservatoryPlan.Station northEast = ObservatoryPlan.stations().get(0);
        assertTrue(northEast.yawDegrees() > 0 && northEast.yawDegrees() < 90, "yaw " + northEast.yawDegrees());
    }

    @Test void lampsChangeWithTheTeamAndUnusedStationsStayPlainDeck() {
        Map<ObservatoryPlan.Cell, String> two = ObservatoryPlan.blocks(List.of(ObservatoryBlockNames.LAMP_BLOCKED, ObservatoryBlockNames.LAMP_UNKNOWN), null);
        ObservatoryPlan.Station first = ObservatoryPlan.stations().get(0), third = ObservatoryPlan.stations().get(2);
        assertEquals(ObservatoryBlockNames.LAMP_BLOCKED, two.get(first.lamp()));
        assertEquals(ObservatoryBlockNames.PLINTH, two.get(first.marker()));
        assertEquals(ObservatoryBlockNames.DECK, two.get(third.marker()));
        assertNull(two.get(third.lamp()));
        assertNull(two.get(ObservatoryPlan.LEAD.lamp()), "no lead, no lead lamp");
    }

    @Test void theEntranceIsOpenAndTheArrivalSpotIsFree() {
        Map<ObservatoryPlan.Cell, String> blocks = ObservatoryPlan.blocks(lamps(12), ObservatoryBlockNames.LAMP_IDLE);
        for (int x = ObservatoryPlan.ENTRANCE_MIN_X; x <= ObservatoryPlan.ENTRANCE_MAX_X; x++)
            for (int y = 1; y <= 3; y++) assertNull(blocks.get(new ObservatoryPlan.Cell(x, y, ObservatoryPlan.ENTRANCE_Z)), "entrance blocked at x " + x);
        assertNull(blocks.get(ObservatoryPlan.ARRIVAL));
        assertNull(blocks.get(ObservatoryPlan.ARRIVAL.up(1)));
        assertNotNull(blocks.get(new ObservatoryPlan.Cell(ObservatoryPlan.ARRIVAL.x(), 0, ObservatoryPlan.ARRIVAL.z())));
    }

    @Test void anUnknownStateGetsTheUnlitLampWhateverItLastWas() {
        assertEquals(ObservatoryBlockNames.LAMP_UNKNOWN, ObservatoryPlan.lampFor("WORKING", false));
        assertEquals(ObservatoryBlockNames.LAMP_WORKING, ObservatoryPlan.lampFor("WORKING", true));
        assertEquals(0, ObservatoryBlockNames.LIGHT.get(ObservatoryBlockNames.LAMP_UNKNOWN));
    }

    private static List<String> lamps(int count) { return java.util.Collections.nCopies(count, ObservatoryBlockNames.LAMP_IDLE); }
}
