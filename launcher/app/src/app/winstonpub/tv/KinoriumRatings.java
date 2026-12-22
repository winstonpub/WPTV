package app.winstonpub.tv;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the Kinorium community score from public list cards. */
final class KinoriumRatings {
    private static final Pattern TOKENS = Pattern.compile(
            "<[^>]*\\bdata-movieid=[\"'](\\d+)[\"'][^>]*>|"
            + "<li\\b[^>]*\\bclass=[\"'][^\"']*\\brating_kinorium\\b[^\"']*[\"'][^>]*>(.*?)</li>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern VALUE = Pattern.compile(
            "<(?:span|div)\\b[^>]*\\bclass=[\"'][^\"']*\\bvalue\\b[^\"']*[\"'][^>]*>\\s*([0-9]{1,2}(?:[.,][0-9]+)?)\\s*<",
            Pattern.CASE_INSENSITIVE);

    static Map<Integer, Double> parse(String html) {
        Map<Integer, Double> scores = new HashMap<>();
        Matcher tokens = TOKENS.matcher(html);
        int id = 0;
        int lastIdPosition = -1;
        while (tokens.find()) {
            if (tokens.group(1) != null) {
                try { id = Integer.parseInt(tokens.group(1)); }
                catch (NumberFormatException e) { id = 0; }
                lastIdPosition = tokens.end();
            } else if (id > 0 && lastIdPosition >= 0 && tokens.start() - lastIdPosition < 12000) {
                Matcher value = VALUE.matcher(tokens.group(2));
                if (!value.find()) continue;
                try {
                    double score = Double.parseDouble(value.group(1).replace(',', '.'));
                    if (score > 0 && score <= 10) scores.put(id, score);
                } catch (NumberFormatException ignored) {}
            }
        }
        return scores;
    }

    private KinoriumRatings() {}
}
