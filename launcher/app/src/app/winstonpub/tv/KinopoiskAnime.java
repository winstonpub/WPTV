package app.winstonpub.tv;

import java.util.ArrayList;
import java.util.List;

/** Public anime titles with Kinopoisk viewing links. These are not account recommendations. */
final class KinopoiskAnime {
    private static final String[][] TITLES = {
        {"370", "Унесённые призраками", "4726854ee2be6d928a2d852281fa18f9", "movie"},
        {"1253941", "Здравствуй, мир", "4e73b42e6a1810f3af3db3c9be3a797d", "movie"},
        {"1071383", "Мальчик и птица", "8c26c9f343a24dde9da7e68a949e4a93", "movie"},
        {"879160", "Парад смерти", "477556f89f945c2a85031eaadc2972b7", "tv"},
        {"971114", "Re:ZERO — Жизнь с нуля в альтернативном мире", "4be416847fb596e59ecc9dfee0918fa2", "tv"},
        {"1274280", "Сага о Винланде", "4bb6840913d08f678d53d6446b87785f", "tv"},
        {"1047593", "Созданный в Бездне", "b7650642dd274f7db61cb1c4fe970fab", "tv"},
        {"5458831", "Дандадан", "0675717a903b479187ebe35cbe0b258c", "tv"}
    };

    static List<Recs.Pick> now() {
        List<Recs.Pick> out = new ArrayList<>();
        int start = (int)((System.currentTimeMillis() / 3600000L) % TITLES.length);
        for (int i = 0; i < TITLES.length && i < Prefs.cards(); i++) {
            String[] t = TITLES[(start + i) % TITLES.length];
            Recs.Pick p = new Recs.Pick();
            p.id = Integer.parseInt(t[0]);
            p.title = t[1];
            p.kind = t[3];
            p.backdrop = "kp-" + p.id + ".jpg";
            p.artUrl = "https://st.kp.yandex.net/images/film_big/" + p.id + ".jpg";
            p.publicUrl = "https://www.kinopoisk.ru/" + ("tv".equals(t[3]) ? "series/" : "film/") + p.id + "/";
            p.launchUrl = "https://hd.kinopoisk.ru/film/" + t[2] + ("tv".equals(t[3]) ? "?content_tab=series" : "");
            p.meta = "Кинопоиск · Аниме · Каталог";
            out.add(p);
        }
        return out;
    }
}
