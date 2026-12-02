package com.tech.orbi.service;

import com.tech.orbi.dto.LocationDto;
import com.tech.orbi.dto.RouteDirectionsDto;
import com.tech.orbi.dto.RouteDirectionsDto.ExtraInfo;
import com.tech.orbi.dto.RouteDirectionsDto.ExtraSummary;
import com.tech.orbi.dto.RouteDirectionsDto.Geometry;
import com.tech.orbi.dto.RouteDirectionsDto.Point;
import com.tech.orbi.dto.RouteDirectionsDto.Segment;
import com.tech.orbi.dto.RouteDirectionsDto.Step;
import com.tech.orbi.dto.ors.OrsDtos;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

@Component
public class OpenRouteServiceClient {

    static final int MAX_MATRIX_ROUTES = 3500;
    static final int MAX_DIRECTIONS_WAYPOINTS = 50;

    private static final String MATRIX_PATH = "/v2/matrix/driving-car";
    private static final String DIRECTIONS_PATH = "/v2/directions/driving-car/geojson";
    private static final List<String> EXTRA_INFO = List.of(
            "surface", "waytype", "waycategory", "tollways"
    );

    private final RestClient restClient;
    private final String apiKey;

    public OpenRouteServiceClient(
            RestClient.Builder restClientBuilder,
            @Value("${ors.base-url}") String baseUrl,
            @Value("${ors.api-key:}") String apiKey) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
        this.apiKey = apiKey;
    }

    public double[][] getDistanceMatrix(List<LocationDto> locations) {
        if (locations == null || locations.isEmpty() || locations.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("A lista de localizações não pode ser nula, vazia ou conter elementos nulos.");
        }
        requireApiKey();

        var coordinates = locations.stream()
                .map(location -> List.of(location.longitude(), location.latitude()))
                .toList();
        int n = coordinates.size();

        if ((long) n * n <= MAX_MATRIX_ROUTES) {
            var request = new OrsDtos.MatrixRequest(coordinates, List.of("distance"), "km", false);
            return executeMatrixRequest(request, n, n);
        }

        // Fatiamento automático para respeitar o limite da API pública do ORS (sources * destinations <= 3500)
        double[][] fullMatrix = new double[n][n];
        int colChunkSize = Math.min(n, MAX_MATRIX_ROUTES);
        int rowChunkSize = Math.max(1, MAX_MATRIX_ROUTES / colChunkSize);

        for (int rowStart = 0; rowStart < n; rowStart += rowChunkSize) {
            int rowEnd = Math.min(n, rowStart + rowChunkSize);
            List<Integer> sources = IntStream.range(rowStart, rowEnd).boxed().toList();

            for (int colStart = 0; colStart < n; colStart += colChunkSize) {
                int colEnd = Math.min(n, colStart + colChunkSize);
                List<Integer> destinations = IntStream.range(colStart, colEnd).boxed().toList();

                var request = new OrsDtos.MatrixRequest(
                        coordinates,
                        List.of("distance"),
                        "km",
                        false,
                        sources,
                        destinations
                );
                double[][] subMatrix = executeMatrixRequest(request, sources.size(), destinations.size());
                for (int r = 0; r < sources.size(); r++) {
                    System.arraycopy(subMatrix[r], 0, fullMatrix[rowStart + r], colStart, destinations.size());
                }
            }
        }
        return fullMatrix;
    }

    private double[][] executeMatrixRequest(OrsDtos.MatrixRequest request, int expectedRows, int expectedCols) {
        try {
            var response = restClient.post()
                    .uri(MATRIX_PATH)
                    .header(HttpHeaders.AUTHORIZATION, apiKey)
                    .body(request)
                    .retrieve()
                    .body(OrsDtos.MatrixResponse.class);
            return toValidatedMatrix(response, expectedRows, expectedCols);
        } catch (RestClientResponseException exception) {
            throw new IllegalStateException(
                    "O OpenRouteService não conseguiu calcular a matriz de distâncias (HTTP "
                            + exception.getStatusCode().value() + ").",
                    exception
            );
        } catch (RestClientException exception) {
            throw new IllegalStateException(
                    "Não foi possível comunicar com o OpenRouteService para calcular a matriz de distâncias.",
                    exception
            );
        }
    }

    public RouteDirectionsDto getDirections(List<Point> points) {
        validatePoints(points);
        requireApiKey();

        if (points.size() <= MAX_DIRECTIONS_WAYPOINTS) {
            return executeDirectionsRequest(points);
        }

        // Fatiamento automático para respeitar o limite de 50 waypoints por requisição do ORS Directions
        List<RouteDirectionsDto> chunks = new ArrayList<>();
        int step = MAX_DIRECTIONS_WAYPOINTS - 1;
        for (int start = 0; start < points.size() - 1; start += step) {
            int end = Math.min(points.size(), start + MAX_DIRECTIONS_WAYPOINTS);
            chunks.add(executeDirectionsRequest(points.subList(start, end)));
            if (end == points.size()) {
                break;
            }
        }
        return mergeDirections(chunks);
    }

    private RouteDirectionsDto executeDirectionsRequest(List<Point> points) {
        var coordinates = points.stream()
                .map(point -> List.of(point.longitude(), point.latitude()))
                .toList();
        var request = new OrsDtos.DirectionsRequest(coordinates, true, "m", EXTRA_INFO);

        try {
            var response = restClient.post()
                    .uri(DIRECTIONS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, apiKey)
                    .body(request)
                    .retrieve()
                    .body(OrsDtos.DirectionsResponse.class);
            return toDirectionsDto(response);
        } catch (RestClientResponseException exception) {
            throw new IllegalStateException(
                    "O OpenRouteService não conseguiu calcular as direções da rota (HTTP "
                            + exception.getStatusCode().value() + ").",
                    exception
            );
        } catch (RestClientException exception) {
            throw new IllegalStateException(
                    "Não foi possível comunicar com o OpenRouteService para calcular as direções da rota.",
                    exception
            );
        }
    }

    private RouteDirectionsDto mergeDirections(List<RouteDirectionsDto> chunks) {
        double totalDistance = 0.0;
        double totalDuration = 0.0;
        List<List<Double>> mergedCoordinates = new ArrayList<>();
        List<Segment> mergedSegments = new ArrayList<>();
        Map<String, List<List<Integer>>> mergedExtraValues = new LinkedHashMap<>();
        Map<String, Map<Integer, Double>> mergedExtraDistByValue = new LinkedHashMap<>();

        for (RouteDirectionsDto chunk : chunks) {
            totalDistance += chunk.distanceMeters();
            totalDuration += chunk.durationSeconds();

            int coordOffset = mergedCoordinates.isEmpty() ? 0 : (mergedCoordinates.size() - 1);
            List<List<Double>> chunkCoords = chunk.geometry().coordinates();
            if (mergedCoordinates.isEmpty()) {
                mergedCoordinates.addAll(chunkCoords);
            } else if (chunkCoords.size() > 1) {
                mergedCoordinates.addAll(chunkCoords.subList(1, chunkCoords.size()));
            }

            for (Segment segment : chunk.segments()) {
                List<Step> shiftedSteps = segment.steps().stream()
                        .map(s -> new Step(
                                s.name(),
                                s.instruction(),
                                s.distanceMeters(),
                                s.durationSeconds(),
                                s.type(),
                                s.wayPoints().stream().map(wp -> wp + coordOffset).toList()
                        ))
                        .toList();
                mergedSegments.add(new Segment(segment.distanceMeters(), segment.durationSeconds(), shiftedSteps));
            }

            if (chunk.extras() != null) {
                for (Map.Entry<String, ExtraInfo> entry : chunk.extras().entrySet()) {
                    String extraName = entry.getKey();
                    ExtraInfo info = entry.getValue();
                    List<List<Integer>> valuesList = mergedExtraValues.computeIfAbsent(extraName, k -> new ArrayList<>());
                    if (info.values() != null) {
                        for (List<Integer> v : info.values()) {
                            valuesList.add(List.of(v.get(0) + coordOffset, v.get(1) + coordOffset, v.get(2)));
                        }
                    }
                    Map<Integer, Double> distMap = mergedExtraDistByValue.computeIfAbsent(extraName, k -> new LinkedHashMap<>());
                    if (info.summary() != null) {
                        for (ExtraSummary sum : info.summary()) {
                            distMap.merge(sum.value(), sum.distanceMeters(), Double::sum);
                        }
                    }
                }
            }
        }

        Map<String, ExtraInfo> mergedExtras = new LinkedHashMap<>();
        for (String extraName : mergedExtraValues.keySet()) {
            Map<Integer, Double> distMap = mergedExtraDistByValue.getOrDefault(extraName, Map.of());
            double extraTotalDist = distMap.values().stream().mapToDouble(Double::doubleValue).sum();
            List<ExtraSummary> summaries = distMap.entrySet().stream()
                    .map(e -> new ExtraSummary(
                            e.getKey(),
                            e.getValue(),
                            extraTotalDist > 0 ? (e.getValue() / extraTotalDist) * 100.0 : 0.0
                    ))
                    .toList();
            mergedExtras.put(extraName, new ExtraInfo(mergedExtraValues.get(extraName), summaries));
        }

        return new RouteDirectionsDto(
                null,
                totalDistance,
                totalDuration,
                new Geometry("LineString", mergedCoordinates),
                mergedSegments,
                mergedExtras
        );
    }

    private void requireApiKey() {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "A chave do OpenRouteService não está configurada. Defina a variável de ambiente ORS_API_KEY.");
        }
    }

    private void validatePoints(List<Point> points) {
        if (points == null || points.size() < 2 || points.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException("São necessários pelo menos dois pontos válidos para calcular as direções.");
        }
        for (Point point : points) {
            if (!Double.isFinite(point.latitude()) || point.latitude() < -90 || point.latitude() > 90
                    || !Double.isFinite(point.longitude()) || point.longitude() < -180 || point.longitude() > 180) {
                throw new IllegalArgumentException("A lista de pontos contém uma coordenada inválida.");
            }
        }
    }

    private double[][] toValidatedMatrix(OrsDtos.MatrixResponse response, int expectedRows, int expectedCols) {
        if (response == null || response.distances() == null || response.distances().length != expectedRows) {
            throw invalidMatrixException();
        }

        double[][] matrix = new double[expectedRows][expectedCols];
        for (int i = 0; i < expectedRows; i++) {
            Double[] sourceRow = response.distances()[i];
            if (sourceRow == null || sourceRow.length != expectedCols) {
                throw invalidMatrixException();
            }
            for (int j = 0; j < expectedCols; j++) {
                Double distance = sourceRow[j];
                if (distance == null || !Double.isFinite(distance) || distance < 0) {
                    throw invalidMatrixException();
                }
                matrix[i][j] = distance;
            }
        }
        return matrix;
    }

    private RouteDirectionsDto toDirectionsDto(OrsDtos.DirectionsResponse response) {
        if (response == null || !"FeatureCollection".equals(response.type())
                || response.features() == null || response.features().isEmpty()) {
            throw invalidDirectionsException();
        }

        var feature = response.features().getFirst();
        if (feature == null || feature.geometry() == null || feature.properties() == null) {
            throw invalidDirectionsException();
        }

        var geometry = feature.geometry();
        var properties = feature.properties();
        if (!"LineString".equals(geometry.type()) || geometry.coordinates() == null
                || geometry.coordinates().isEmpty()
                || geometry.coordinates().stream().anyMatch(this::isInvalidCoordinate)
                || properties.summary() == null || properties.segments() == null) {
            throw invalidDirectionsException();
        }

        List<Segment> segments = properties.segments().stream().map(this::toSegment).toList();
        return new RouteDirectionsDto(
                null,
                requireNonNegative(properties.summary().distance()),
                requireNonNegative(properties.summary().duration()),
                new Geometry(geometry.type(), geometry.coordinates()),
                segments,
                toExtras(properties.extras())
        );
    }

    private Segment toSegment(OrsDtos.Segment segment) {
        if (segment == null || segment.steps() == null) {
            throw invalidDirectionsException();
        }
        return new Segment(
                requireNonNegative(segment.distance()),
                requireNonNegative(segment.duration()),
                segment.steps().stream().map(this::toStep).toList()
        );
    }

    private Step toStep(OrsDtos.Step step) {
        if (step == null || step.instruction() == null || step.type() == null || step.wayPoints() == null) {
            throw invalidDirectionsException();
        }
        return new Step(
                step.name(),
                step.instruction(),
                requireNonNegative(step.distance()),
                requireNonNegative(step.duration()),
                step.type(),
                step.wayPoints()
        );
    }

    private Map<String, ExtraInfo> toExtras(Map<String, OrsDtos.ExtraInfo> orsExtras) {
        Map<String, ExtraInfo> extras = new LinkedHashMap<>();
        if (orsExtras == null) {
            return extras;
        }

        for (String name : EXTRA_INFO) {
            OrsDtos.ExtraInfo extra = orsExtras.get(name);
            if (extra == null) {
                continue;
            }
            List<List<Integer>> values = extra.values() == null
                    ? List.of()
                    : extra.values().stream().map(this::validateExtraValue).toList();
            List<ExtraSummary> summary = extra.summary() == null
                    ? List.of()
                    : extra.summary().stream().map(this::toExtraSummary).toList();
            extras.put(name, new ExtraInfo(values, summary));
        }
        return extras;
    }

    private List<Integer> validateExtraValue(List<Integer> value) {
        if (value == null || value.size() != 3 || value.stream().anyMatch(java.util.Objects::isNull)) {
            throw invalidDirectionsException();
        }
        return value;
    }

    private ExtraSummary toExtraSummary(OrsDtos.ExtraSummary summary) {
        if (summary == null || summary.value() == null) {
            throw invalidDirectionsException();
        }
        return new ExtraSummary(
                summary.value(),
                requireNonNegative(summary.distance()),
                requireNonNegative(summary.amount())
        );
    }

    private boolean isInvalidCoordinate(List<Double> coordinate) {
        return coordinate == null || coordinate.size() < 2
                || coordinate.get(0) == null || coordinate.get(1) == null
                || !Double.isFinite(coordinate.get(0)) || !Double.isFinite(coordinate.get(1));
    }

    private double requireNonNegative(Double value) {
        if (value == null || !Double.isFinite(value) || value < 0) {
            throw invalidDirectionsException();
        }
        return value;
    }

    private IllegalStateException invalidMatrixException() {
        return new IllegalStateException(
                "O OpenRouteService retornou uma matriz de distâncias inválida ou incompatível com as localizações.");
    }

    private IllegalStateException invalidDirectionsException() {
        return new IllegalStateException(
                "O OpenRouteService retornou direções inválidas ou incompletas para a rota.");
    }
}
