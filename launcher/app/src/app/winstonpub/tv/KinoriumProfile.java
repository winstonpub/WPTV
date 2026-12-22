package app.winstonpub.tv;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only public markup; no account cookies, passwords or hidden endpoints. */
final class KinoriumProfile {
    private static final Pattern TAG = Pattern.compile("<(?:div|li|span|a|link|meta)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("([\\w:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

    static final class Movie {
        final int id;
        final String title;
        final boolean serial;
        double rating;
        Movie(int id, String title, boolean serial) { this.id = id; this.title = title; this.serial = serial; }
    }

    static final class Lists {
        String userId = "";
        int watchlistCount = -1;
        boolean watchlistPrivate;
        int observedCards;
        int lastPage = 1;
        final Map<Integer, Movie> future = new LinkedHashMap<>();
        final Set<Integer> watched = new HashSet<>();
    }

    static String nickname(String input) {
        String value = input == null ? "" : input.trim();
        if (value.startsWith("https://") || value.startsWith("http://")) {
            try {
                java.net.URI uri = java.net.URI.create(value);
                String host = uri.getHost();
                if (!"ru.kinorium.com".equals(host) && !"kinorium.com".equals(host)
                        && !"en.kinorium.com".equals(host) && !"ua.kinorium.com".equals(host)) return "";
                Matcher link = Pattern.compile("^/(?:user/(\\d+)|u/([A-Za-z0-9_.-]+))(?:/|$)").matcher(uri.getPath());
                if (!link.find()) return "";
                value = link.group(1) != null ? link.group(1) : link.group(2);
            } catch (RuntimeException e) { return ""; }
        }
        if (value.startsWith("@")) value = value.substring(1);
        return value.matches("[A-Za-z0-9_.-]{1,64}") && !value.equals(".") && !value.equals("..") ? value : "";
    }

    static Lists parse(String html, boolean watchlist) {
        Lists lists = new Lists();
        if (watchlist) {
            Matcher pages = Pattern.compile("(?:/watchlist/\\?page=|data-page=[\"'])(\\d+)").matcher(html);
            while (pages.find()) {
                try { lists.lastPage = Math.max(lists.lastPage, Integer.parseInt(pages.group(1))); }
                catch (NumberFormatException ignored) {}
            }
        }
        Matcher listLink = Pattern.compile("<a\\b[^>]*href=[\"'][^\"']*/collection/movie/future/[^\"']*[\"'][^>]*>(.*?)</a>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
        while (listLink.find()) {
            String link = listLink.group();
            Matcher count = Pattern.compile("class=[\"']counter[\"'][^>]*>\\s*([0-9]+)\\s*<").matcher(link);
            if (count.find()) {
                try { lists.watchlistCount = Integer.parseInt(count.group(1)); } catch (NumberFormatException ignored) {}
                Matcher className = Pattern.compile("<a\\b[^>]*class=[\"']([^\"']*)[\"']").matcher(link);
                lists.watchlistPrivate = className.find() && java.util.Arrays.asList(className.group(1).split("\\s+")).contains("private");
                break;
            }
        }
        Matcher tags = TAG.matcher(html);
        while (tags.find()) {
            String tag = tags.group();
            if (tag.contains("rel=\"canonical\"") || tag.contains("rel='canonical'")) {
                Matcher id = Pattern.compile("/user/(\\d+)(?:/|$)").matcher(tag);
                if (id.find()) lists.userId = id.group(1);
            }
            if (!tag.contains("data-movieid") || !tag.contains("data-moviename")) continue;
            Map<String, String> attrs = attributes(tag);
            String rawId = attrs.get("data-movieid");
            String title = decode(attrs.getOrDefault("data-moviename", ""));
            int id;
            try { id = Integer.parseInt(rawId); } catch (RuntimeException e) { continue; }
            if (id <= 0 || title.isEmpty() || "true".equals(attrs.get("data-isepisode"))) continue;
            lists.observedCards++;
            String state = attrs.getOrDefault("data-status", "");
            String classes = attrs.getOrDefault("class", "");
            if (state.isEmpty()) {
                if (classes.matches(".*(?:^|\\s)done(?:\\s|$).*")) state = "done";
                else if (classes.matches(".*(?:^|\\s)future(?:\\s|$).*")) state = "future";
            }
            if ("done".equals(state)) { lists.watched.add(id); continue; }
            if (!"future".equals(state) && !(watchlist && state.isEmpty() && classes.contains("poster"))) continue;
            boolean serial = "1".equals(attrs.get("data-isserial"));
            if (watchlist && !serial) {
                int next = html.indexOf("class=\"item user-status-list", tags.end());
                int end = next < 0 ? Math.min(html.length(), tags.end() + 9000) : Math.min(next, tags.end() + 9000);
                String card = html.substring(tags.end(), end);
                serial = card.contains("status-list__serial_text") || card.contains("link-info-movie-type-serial")
                        || card.contains("class=\"serial\"");
            }
            if (attrs.containsKey("data-log")) {
                int next = html.indexOf("class=\"item statusWidgetData log_", tags.end());
                int end = next < 0 ? Math.min(html.length(), tags.end() + 12000) : Math.min(next, tags.end() + 12000);
                serial |= html.substring(tags.end(), end).contains("status-list__serial_text");
            }
            Movie prior = lists.future.get(id);
            if (prior == null || serial && !prior.serial) lists.future.put(id, new Movie(id, title, serial));
        }
        lists.future.keySet().removeAll(lists.watched);
        Map<Integer, Double> ratings = KinoriumRatings.parse(html);
        for (Movie movie : lists.future.values()) movie.rating = ratings.getOrDefault(movie.id, 0.0);
        return lists;
    }

    static Map<String, String> attributes(String tag) {
        Map<String, String> result = new LinkedHashMap<>();
        Matcher matcher = ATTR.matcher(tag);
        while (matcher.find()) result.put(matcher.group(1).toLowerCase(Locale.ROOT),
                matcher.group(2) != null ? matcher.group(2) : matcher.group(3));
        return result;
    }

    static String decode(String value) {
        String text = value.replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">");
        Matcher numbers = Pattern.compile("&#(x[0-9a-fA-F]+|[0-9]+);").matcher(text);
        StringBuffer decoded = new StringBuffer();
        while (numbers.find()) {
            try {
                String n = numbers.group(1);
                int point = n.startsWith("x") ? Integer.parseInt(n.substring(1), 16) : Integer.parseInt(n);
                numbers.appendReplacement(decoded, Matcher.quoteReplacement(new String(Character.toChars(point))));
            } catch (RuntimeException e) { numbers.appendReplacement(decoded, Matcher.quoteReplacement(numbers.group())); }
        }
        numbers.appendTail(decoded);
        return decoded.toString().replace("&amp;", "&").trim();
    }
}
