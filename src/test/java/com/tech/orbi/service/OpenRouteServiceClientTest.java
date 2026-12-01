package com.tech.orbi.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tech.orbi.dto.LocationDto;
import com.tech.orbi.dto.RouteDirectionsDto;
import com.tech.orbi.dto.RouteDirectionsDto.Point;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class OpenRouteServiceClientTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void testGetDistanceMatrixBatchesRequestsAbove3500Routes() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenRouteServiceClient client = new OpenRouteServiceClient(builder, "https://ors.local", "test-key");

        int n = 112;
        List<LocationDto> locations = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            locations.add(new LocationDto("Parada " + i, -22.90 + i * 0.001, -47.06 - i * 0.001));
        }

        AtomicInteger callCount = new AtomicInteger(0);
        server.expect(ExpectedCount.times(4), requestTo("https://ors.local/v2/matrix/driving-car"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andRespond(request -> {
                    callCount.incrementAndGet();
                    JsonNode body = objectMapper.readTree(request.getBody().toString());
                    assertEquals(n, body.get("locations").size());
                    JsonNode sources = body.get("sources");
                    JsonNode destinations = body.get("destinations");
                    assertNotNull(sources);
                    assertNotNull(destinations);
                    assertTrue(sources.size() * destinations.size() <= OpenRouteServiceClient.MAX_MATRIX_ROUTES);

                    double[][] sub = new double[sources.size()][destinations.size()];
                    for (int r = 0; r < sources.size(); r++) {
                        int src = sources.get(r).asInt();
                        for (int c = 0; c < destinations.size(); c++) {
                            int dst = destinations.get(c).asInt();
                            sub[r][c] = src == dst ? 0.0 : (src * 1000.0 + dst);
                        }
                    }
                    String json = objectMapper.writeValueAsString(java.util.Map.of("distances", sub));
                    return withSuccess(json, MediaType.APPLICATION_JSON).createResponse(request);
                });

        double[][] matrix = client.getDistanceMatrix(locations);
        server.verify();

        assertEquals(4, callCount.get());
        assertEquals(n, matrix.length);
        assertEquals(n, matrix[0].length);
        assertEquals(0.0, matrix[0][0]);
        assertEquals(111.0, matrix[0][111]);
        assertEquals(111000.0, matrix[111][0]);
        assertEquals(65042.0, matrix[65][42]);
    }

    @Test
    void testGetDistanceMatrixSingleRequestWithinLimit() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenRouteServiceClient client = new OpenRouteServiceClient(builder, "https://ors.local", "test-key");

        List<LocationDto> locations = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            locations.add(new LocationDto("P" + i, -22.90 + i * 0.01, -47.06));
        }

        server.expect(ExpectedCount.once(), requestTo("https://ors.local/v2/matrix/driving-car"))
                .andExpect(request -> {
                    JsonNode body = objectMapper.readTree(request.getBody().toString());
                    assertNull(body.get("sources"));
                    assertNull(body.get("destinations"));
                })
                .andRespond(withSuccess("{\"distances\":[[0,1,2,3,4],[1,0,1,2,3],[2,1,0,1,2],[3,2,1,0,1],[4,3,2,1,0]]}", MediaType.APPLICATION_JSON));

        double[][] matrix = client.getDistanceMatrix(locations);
        server.verify();
        assertEquals(5, matrix.length);
        assertEquals(4.0, matrix[0][4]);
    }

    @Test
    void testGetDirectionsBatchesRequestsAbove50Waypoints() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        OpenRouteServiceClient client = new OpenRouteServiceClient(builder, "https://ors.local", "test-key");

        int totalPoints = 112;
        List<Point> points = new ArrayList<>(totalPoints);
        for (int i = 0; i < totalPoints; i++) {
            points.add(new Point(-22.90 + i * 0.001, -47.06 - i * 0.001));
        }

        AtomicInteger callCount = new AtomicInteger(0);
        server.expect(ExpectedCount.times(3), requestTo("https://ors.local/v2/directions/driving-car/geojson"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andRespond(request -> {
                    int call = callCount.incrementAndGet();
                    JsonNode body = objectMapper.readTree(request.getBody().toString());
                    JsonNode coords = body.get("coordinates");
                    assertTrue(coords.size() <= OpenRouteServiceClient.MAX_DIRECTIONS_WAYPOINTS);

                    List<List<Double>> geomCoords = new ArrayList<>();
                    for (JsonNode c : coords) {
                        geomCoords.add(List.of(c.get(0).asDouble(), c.get(1).asDouble()));
                    }
                    String json = objectMapper.writeValueAsString(java.util.Map.of(
                            "type", "FeatureCollection",
                            "features", List.of(java.util.Map.of(
                                    "geometry", java.util.Map.of("type", "LineString", "coordinates", geomCoords),
                                    "properties", java.util.Map.of(
                                            "summary", java.util.Map.of("distance", 1000.0 * call, "duration", 100.0 * call),
                                            "segments", List.of(java.util.Map.of(
                                                    "distance", 1000.0 * call,
                                                    "duration", 100.0 * call,
                                                    "steps", List.of(java.util.Map.of(
                                                            "name", "Via " + call,
                                                            "instruction", "Siga",
                                                            "distance", 1000.0 * call,
                                                            "duration", 100.0 * call,
                                                            "type", 1,
                                                            "way_points", List.of(0, geomCoords.size() - 1)
                                                    ))
                                            )),
                                            "extras", java.util.Map.of(
                                                    "surface", java.util.Map.of(
                                                            "values", List.of(List.of(0, geomCoords.size() - 1, 3)),
                                                            "summary", List.of(java.util.Map.of(
                                                                    "value", 3,
                                                                    "distance", 1000.0 * call,
                                                                    "amount", 100.0
                                                            ))
                                                    )
                                            )
                                    )
                            ))
                    ));
                    return withSuccess(json, MediaType.APPLICATION_JSON).createResponse(request);
                });

        RouteDirectionsDto result = client.getDirections(points);
        server.verify();

        assertEquals(3, callCount.get());
        assertEquals(6000.0, result.distanceMeters(), 1e-6);
        assertEquals(600.0, result.durationSeconds(), 1e-6);
        assertEquals(totalPoints, result.geometry().coordinates().size());
        assertEquals(3, result.segments().size());
        assertEquals(49, result.segments().get(1).steps().get(0).wayPoints().get(0));
    }
}
