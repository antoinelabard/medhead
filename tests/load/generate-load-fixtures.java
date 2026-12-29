import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Génère contracts/fixtures/load-2000.json, le jeu de la tenue en charge (AD-16, AD-18).
 *
 * <p>Sans dépendance, lancé depuis la racine du dépôt : {@code java tests/load/generate-load-fixtures.java}.
 * Graine fixe : même graine, même fichier (java.util.Random a un algorithme spécifié, identique d'une JVM à
 * l'autre). Chaque hôpital : code unique {@code load-NNNN} sans hospitalId (le registre le dérive du code),
 * position tirée dans contracts/fixtures/bbox.json, 5 à 50 lits, 3 à 8 spécialités du référentiel
 * contracts/reference/specialties.json. Garantie vérifiée avant l'écriture : chaque spécialité du référentiel est
 * offerte par au moins 20 hôpitaux, sinon échec. La première spécialité de l'hôpital i est la (i mod n)-ième des n
 * codes du référentiel ; avec les 80 codes actuels, cela donne au moins 2000 / 80 = 25 hôpitaux par spécialité.
 *
 * <p>Argument facultatif : le fichier à écrire (par défaut contracts/fixtures/load-2000.json).
 */
class GenerateLoadFixtures {

    static final long SEED = 20261221L;
    static final int HOSPITALS = 2000;
    static final int MIN_BEDS = 5;
    static final int MAX_BEDS = 50;
    static final int MIN_SPECIALTIES = 3;
    static final int MAX_SPECIALTIES = 8;
    static final int MIN_HOSPITALS_PER_SPECIALTY = 20;
    /** Positions au dix-millième de degré, comme les autres jeux. */
    static final double GRID = 10_000d;

    public static void main(String[] args) throws IOException {
        Path bboxFile = Path.of("contracts/fixtures/bbox.json");
        Path specialtiesFile = Path.of("contracts/reference/specialties.json");
        Path output = Path.of(args.length > 0 ? args[0] : "contracts/fixtures/load-2000.json");
        if (!Files.isRegularFile(bboxFile) || !Files.isRegularFile(specialtiesFile)) {
            throw new IllegalStateException("Lancer depuis la racine du dépôt : " + bboxFile + " ou "
                    + specialtiesFile + " introuvable");
        }

        String bbox = Files.readString(bboxFile, StandardCharsets.UTF_8);
        // Bornes ramenées sur la grille, vers l'intérieur : une position arrondie reste dans l'emprise.
        long minLat = (long) Math.ceil(number(bbox, "minLatitude") * GRID);
        long maxLat = (long) Math.floor(number(bbox, "maxLatitude") * GRID);
        long minLon = (long) Math.ceil(number(bbox, "minLongitude") * GRID);
        long maxLon = (long) Math.floor(number(bbox, "maxLongitude") * GRID);
        List<String> codes = specialtyCodes(Files.readString(specialtiesFile, StandardCharsets.UTF_8));

        Random random = new Random(SEED);
        int[] offeredBy = new int[codes.size()];
        StringBuilder json = new StringBuilder("[\n");
        for (int i = 0; i < HOSPITALS; i++) {
            long lat = minLat + (long) (random.nextDouble() * (maxLat - minLat + 1));
            long lon = minLon + (long) (random.nextDouble() * (maxLon - minLon + 1));
            int beds = MIN_BEDS + random.nextInt(MAX_BEDS - MIN_BEDS + 1);
            int count = MIN_SPECIALTIES + random.nextInt(MAX_SPECIALTIES - MIN_SPECIALTIES + 1);
            TreeSet<Integer> chosen = new TreeSet<>();
            chosen.add(i % codes.size());
            while (chosen.size() < count) {
                chosen.add(random.nextInt(codes.size()));
            }
            TreeSet<String> specialties = new TreeSet<>();
            for (int index : chosen) {
                specialties.add(codes.get(index));
                offeredBy[index]++;
            }

            String number = String.format(Locale.ROOT, "%04d", i + 1);
            json.append("  {\n")
                    .append("    \"code\": \"load-").append(number).append("\",\n")
                    .append("    \"name\": \"Hôpital de charge ").append(number).append("\",\n")
                    .append("    \"latitude\": ").append(coordinate(lat)).append(",\n")
                    .append("    \"longitude\": ").append(coordinate(lon)).append(",\n")
                    .append("    \"availableBeds\": ").append(beds).append(",\n")
                    .append("    \"specialties\": [");
            String separator = "";
            for (String specialty : specialties) {
                json.append(separator).append('"').append(specialty).append('"');
                separator = ", ";
            }
            json.append("]\n  }").append(i + 1 < HOSPITALS ? ",\n" : "\n");
        }
        json.append("]\n");

        for (int index = 0; index < codes.size(); index++) {
            if (offeredBy[index] < MIN_HOSPITALS_PER_SPECIALTY) {
                throw new IllegalStateException("Spécialité " + codes.get(index) + " offerte par "
                        + offeredBy[index] + " hôpitaux seulement");
            }
        }
        Files.writeString(output, json, StandardCharsets.UTF_8);
        System.out.println(output + " : " + HOSPITALS + " hôpitaux, " + codes.size() + " spécialités, graine " + SEED);
    }

    private static String coordinate(long gridValue) {
        return String.format(Locale.ROOT, "%.4f", gridValue / GRID);
    }

    private static double number(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*(-?[0-9.]+)").matcher(json);
        if (!matcher.find()) {
            throw new IllegalStateException("Champ " + field + " absent de bbox.json");
        }
        return Double.parseDouble(matcher.group(1));
    }

    private static List<String> specialtyCodes(String json) {
        List<String> codes = new ArrayList<>();
        Matcher matcher = Pattern.compile("\"code\"\\s*:\\s*\"([a-z0-9-]+)\"").matcher(json);
        while (matcher.find()) {
            codes.add(matcher.group(1));
        }
        if (codes.size() < MAX_SPECIALTIES) {
            throw new IllegalStateException("Référentiel des spécialités incomplet : " + codes.size() + " codes");
        }
        return codes;
    }
}
