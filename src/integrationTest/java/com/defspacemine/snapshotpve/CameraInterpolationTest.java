package com.defspacemine.snapshotpve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bukkit.Location;
import org.bukkit.Chunk;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CameraInterpolationTest {
    @Test
    void visibilityOptionRejectsUnknownValues() {
        assertTrue(SnapshotPveCamera.parsePlayerVisibility("visible"));
        assertFalse(SnapshotPveCamera.parsePlayerVisibility("hidden"));
        assertThrows(IllegalArgumentException.class, () ->
            SnapshotPveCamera.parsePlayerVisibility("maybe")
        );
    }

    @Test
    void visiblePlaybackChecksWhetherTheCameraChunkWasSent() {
        long sentChunk = Chunk.getChunkKey(-1, 2);
        Player player = (Player) Proxy.newProxyInstance(
            Player.class.getClassLoader(), new Class<?>[] {Player.class},
            (proxy, method, args) -> {
                if (method.getName().equals("isChunkSent") && args[0] instanceof Long key) {
                    return key == sentChunk;
                }
                throw new AssertionError("Unexpected player method: " + method.getName());
            }
        );
        assertTrue(SnapshotPveCamera.isCameraChunkSent(
            player, new SnapshotPveCamera.CameraPoint(-0.5, 65, 32, 0, 0)
        ));
        assertFalse(SnapshotPveCamera.isCameraChunkSent(
            player, new SnapshotPveCamera.CameraPoint(0, 65, 32, 0, 0)
        ));
    }

    @Test
    void interpolationTypesReachExactEndpointsForEveryEasingFactor() {
        for (CameraInterpolation.Type type : CameraInterpolation.Type.values()) {
            for (int easingFactor = 0; easingFactor <= 4; easingFactor++) {
                assertEquals(0, CameraInterpolation.apply(type, easingFactor, 0));
                assertEquals(1, CameraInterpolation.apply(type, easingFactor, 1));
            }
        }
    }

    @Test
    void easingFactorStrengthensTheCurveAroundItsEndpoints() {
        double defaultProgress = CameraInterpolation.apply(
            CameraInterpolation.Type.LINEAR,
            0,
            0.25
        );
        double strongestProgress = CameraInterpolation.apply(
            CameraInterpolation.Type.LINEAR,
            4,
            0.25
        );

        assertTrue(strongestProgress < defaultProgress);
        assertEquals(
            1 - strongestProgress,
            CameraInterpolation.apply(
                CameraInterpolation.Type.LINEAR,
                4,
                0.75
            ),
            0.000001
        );
    }

    @Test
    void acceptsTheRequestedSinusoidalSpelling() {
        assertEquals(
            CameraInterpolation.Type.SINUSOIDAL,
            CameraInterpolation.parseType("sinosudial")
        );
    }

    @Test
    void editsEachPointParameterWithoutChangingTheOthers() {
        Map<String, Object> changes = Map.of(
            "ticks", 75L, "x", 15.5, "y", 80.0, "z", -12.0,
            "pitch", 45.0f, "yaw", -170.0f, "type", "sinusoidal", "easing", 3
        );
        Map<String, String> values = Map.of(
            "ticks", "75", "x", "15.5", "y", "80", "z", "-12",
            "pitch", "45", "yaw", "190", "type", "sinusoidal", "easing", "3"
        );
        Map<String, String> keys = Map.of(
            "ticks", "ticksToNext", "type", "interpolation", "easing", "easingFactor"
        );
        for (String parameter : changes.keySet()) {
            List<SnapshotPveCamera.InterpolationPoint> points = new ArrayList<>(
                List.of(point(20), point(0))
            );
            Map<String, Object> expected = new java.util.LinkedHashMap<>(
                points.get(0).toMap()
            );
            expected.put(keys.getOrDefault(parameter, parameter), changes.get(parameter));
            Map<String, Object> nextPoint = points.get(1).toMap();
            SnapshotPveCamera.editInterpolationPoint(
                points, "dolly", 1, parameter, values.get(parameter)
            );
            assertEquals(expected, points.get(0).toMap(), parameter);
            assertEquals(nextPoint, points.get(1).toMap(), parameter);
        }
    }

    @Test
    void rejectsInvalidEditsWithoutChangingThePath() {
        List<SnapshotPveCamera.InterpolationPoint> points = new ArrayList<>(
            List.of(point(20), point(0))
        );
        Map<String, Object> original = points.get(0).toMap();
        for (String[] edit : List.of(
            new String[] {"ticks", "0"},
            new String[] {"x", "30000000"},
            new String[] {"y", "NaN"},
            new String[] {"pitch", "90.1"},
            new String[] {"type", "unknown"},
            new String[] {"easing", "5"},
            new String[] {"unknown", "1"}
        )) {
            assertThrows(IllegalArgumentException.class, () ->
                SnapshotPveCamera.editInterpolationPoint(points, "dolly", 1, edit[0], edit[1])
            );
            assertEquals(original, points.get(0).toMap());
        }
        assertThrows(IllegalArgumentException.class, () ->
            SnapshotPveCamera.editInterpolationPoint(points, "dolly", 3, "x", "1")
        );
        SnapshotPveCamera.editInterpolationPoint(points, "dolly", 2, "ticks", "0");
    }

    @Test
    void editedPointSurvivesYamlRoundTrip(@TempDir Path directory) throws IOException {
        List<SnapshotPveCamera.InterpolationPoint> points = new ArrayList<>(
            List.of(point(20), point(0))
        );
        SnapshotPveCamera.editInterpolationPoint(points, "dolly", 1, "type", "exponential");
        SnapshotPveCamera.editInterpolationPoint(points, "dolly", 1, "easing", "4");
        YamlConfiguration config = new YamlConfiguration();
        config.set("points", points.stream().map(SnapshotPveCamera.InterpolationPoint::toMap).toList());
        java.io.File file = directory.resolve("camera.yml").toFile();
        config.save(file);
        Object loaded = YamlConfiguration.loadConfiguration(file).getList("points").get(0);
        assertTrue(loaded instanceof Map<?, ?>);
        assertEquals(
            points.get(0).toMap(),
            SnapshotPveCamera.InterpolationPoint.fromMap((Map<?, ?>) loaded, "dolly").toMap()
        );
    }

    @Test
    void relativeEditsResolveAgainstEachPlayerAndPreserveOtherAxes() {
        SnapshotPveCamera.InterpolationPoint relative = point(20)
            .withEditedParameter("x", "~")
            .withEditedParameter("z", "~-4.5");

        assertEquals("~0.0", relative.toMap().get("x"));
        assertEquals(2.0, relative.toMap().get("y"));
        assertEquals("~-4.5", relative.toMap().get("z"));
        Map<String, Object> first = relative.resolve(new Location(null, 10, 70, 30)).toMap();
        Map<String, Object> second = relative.resolve(new Location(null, -20, 80, 5)).toMap();
        assertEquals(10.0, first.get("x"));
        assertEquals(2.0, first.get("y"));
        assertEquals(25.5, first.get("z"));
        assertEquals(-20.0, second.get("x"));
        assertEquals(0.5, second.get("z"));
        assertEquals(7.0, relative.withEditedParameter("x", "7")
            .resolve(new Location(null, 10, 70, 30)).toMap().get("x"));
    }

    @Test
    void explicitPointAcceptsMixedRelativeAndAbsoluteCoordinates() {
        SnapshotPveCamera.InterpolationPoint point = SnapshotPveCamera.parseExplicitPoint(
            new String[] {
                "setpoint", "dolly", "1", "20", "~", "72", "~-4.5", "10", "190",
                "linear", "1"
            }, 4,
            20, CameraInterpolation.Type.LINEAR, 1
        );
        assertEquals("~0.0", point.toMap().get("x"));
        assertEquals(72.0, point.toMap().get("y"));
        assertEquals("~-4.5", point.toMap().get("z"));
        assertEquals(-170.0f, point.toMap().get("yaw"));
        Map<String, Object> first = point.resolve(new Location(null, 10, 70, 30)).toMap();
        Map<String, Object> second = point.resolve(new Location(null, -20, 80, 5)).toMap();
        assertEquals(10.0, first.get("x"));
        assertEquals(72.0, first.get("y"));
        assertEquals(25.5, first.get("z"));
        assertEquals(-20.0, second.get("x"));
        assertEquals(0.5, second.get("z"));
        assertEquals(point.toMap(),
            SnapshotPveCamera.InterpolationPoint.fromMap(point.toMap(), "dolly").toMap());
    }

    @Test
    void explicitPointRejectsInvalidRelativeCoordinatesAndRotations() {
        for (String[] values : List.of(
            new String[] {"~~", "72", "3", "0", "0"},
            new String[] {"~NaN", "72", "3", "0", "0"},
            new String[] {"1", "72", "3", "~", "0"}
        )) {
            assertThrows(IllegalArgumentException.class, () ->
                SnapshotPveCamera.parseExplicitPoint(
                    values, 0, 20, CameraInterpolation.Type.LINEAR, 1
                )
            );
        }
    }

    @Test
    void relativeCoordinatesSurviveYamlAndRejectInvalidOffsets(@TempDir Path directory)
        throws IOException {
        SnapshotPveCamera.InterpolationPoint point = point(20)
            .withEditedParameter("y", "~1.5")
            .withEditedParameter("x", "~2");
        YamlConfiguration config = new YamlConfiguration();
        config.set("points", List.of(point.toMap()));
        java.io.File file = directory.resolve("relative.yml").toFile();
        config.save(file);
        Map<?, ?> loaded = (Map<?, ?>) YamlConfiguration.loadConfiguration(file)
            .getList("points").get(0);
        SnapshotPveCamera.InterpolationPoint restored =
            SnapshotPveCamera.InterpolationPoint.fromMap(loaded, "dolly");
        assertEquals(point.toMap(), restored.toMap());
        assertEquals(71.5, restored.resolve(new Location(null, 10, 70, 30)).toMap().get("y"));
        assertThrows(IllegalArgumentException.class, () -> point.withEditedParameter("x", "~~"));
        assertThrows(IllegalArgumentException.class, () -> point.withEditedParameter("y", "~NaN"));
        assertThrows(IllegalArgumentException.class, () ->
            point.resolve(new Location(null, 29_999_984, 70, 30))
        );
    }

    @Test
    void interpolatesBetweenRelativeAndAbsolutePointsForEachPlayer() {
        SnapshotPveCamera.InterpolationPoint start = point(20)
            .withEditedParameter("x", "~")
            .withEditedParameter("z", "~2");
        SnapshotPveCamera.InterpolationPoint end = point(0)
            .withEditedParameter("x", "20")
            .withEditedParameter("z", "~-2");
        Location firstOrigin = new Location(null, 10, 70, 30);
        Location secondOrigin = new Location(null, -10, 70, 10);
        Location firstMidpoint = new SnapshotPveCamera.InterpolationSegment(
            start.resolve(firstOrigin), end.resolve(firstOrigin)
        ).evaluate(10).toLocation(null);
        Location secondMidpoint = new SnapshotPveCamera.InterpolationSegment(
            start.resolve(secondOrigin), end.resolve(secondOrigin)
        ).evaluate(10).toLocation(null);
        assertEquals(15, firstMidpoint.getX());
        assertEquals(30, firstMidpoint.getZ());
        assertEquals(5, secondMidpoint.getX());
        assertEquals(10, secondMidpoint.getZ());
    }

    private static SnapshotPveCamera.InterpolationPoint point(long ticks) {
        return new SnapshotPveCamera.InterpolationPoint(
            new SnapshotPveCamera.CameraPoint(1, 2, 3, 10, 20),
            ticks,
            CameraInterpolation.Type.LINEAR,
            1
        );
    }
}
