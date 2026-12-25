package app.winstonpub.tv;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;

/** Offline suggestions. Editor text stays on the device and is never saved. */
final class KeyboardWords {
    private static final String[] RU=("привет приветствие приветливый приветствую приветствия приветливо приветствовать "
            +"как что это я ты он она мы вы они и в на с не да нет для по из за от до к у о "
            +"сегодня завтра вчера сейчас потом хорошо спасибо пожалуйста здравствуйте добрый день вечер утро "
            +"мне тебя вас нас мой твой ваш есть будет был была быть можно нужно хочу хочу фильм фильмы сериал сериалы "
            +"смотреть просмотр музыка видео телевизор приложение приложения настройки поиск найти открыть "
            +"работа дом город погода время слово сообщение написать ответ помощь русский английский язык "
            +"люблю нравится очень всё все тут там где когда почему кто какой какая какой-то новый новая "
            +"большой маленький первый второй лучший жизнь мир человек люди книга школа друзья приветик").split(" ");
    private static final String[] EN=("hello help helpful helping hellos how what this is I you he she we they the a an and or "
            +"to of in on for with from at by not yes no please thanks thank good morning evening today tomorrow "
            +"now later can could would should want need have has be are was were movie movies series watch video music "
            +"app apps settings search open world time day weather message write answer language English Russian "
            +"my your our their your name great new first second best friend friends welcome welcome back").split(" ");
    private static String next(String word,boolean ru) {
        if(ru) switch(word) {
            case "привет": return "как всем друг";
            case "как": return "дела тебя погода";
            case "добрый": return "день вечер человек";
            case "доброе": return "утро время слово";
            case "спасибо": return "большое вам за";
            case "хочу": return "смотреть найти открыть";
            case "новый": return "фильм сериал день";
            default: return "";
        }
        switch(word) {
            case "hello": return "world how there";
            case "how": return "are is do";
            case "thank": return "you for all";
            case "want": return "to a the";
            default: return "";
        }
    }
    static int wordStart(String before) {
        int i=before.length();
        while(i>0 && Character.isLetter(before.charAt(i-1))) i--;
        return i;
    }
    static String[] suggest(String before,boolean ru) {
        Locale locale=ru?new Locale("ru"):Locale.ENGLISH;
        int start=wordStart(before);
        String prefix=before.substring(start).toLowerCase(locale);
        LinkedHashSet<String> out=new LinkedHashSet<>();
        if(prefix.isEmpty()) {
            int end=before.length();
            while(end>0 && !Character.isLetter(before.charAt(end-1))) end--;
            int from=wordStart(before.substring(0,end));
            String previous=before.substring(from,end).toLowerCase(locale);
            for(String s:next(previous,ru).split(" ")) if(!s.isEmpty()) out.add(s);
        }
        // Match the script actually entered, even if an external keyboard was used.
        boolean cyrillic=prefix.length()>0 && Character.UnicodeScript.of(prefix.codePointAt(0))==Character.UnicodeScript.CYRILLIC;
        boolean latin=prefix.length()>0 && Character.UnicodeScript.of(prefix.codePointAt(0))==Character.UnicodeScript.LATIN;
        String[] dictionary=cyrillic?RU:latin?EN:ru?RU:EN;
        for(String word:dictionary) {
            if(word.toLowerCase(locale).startsWith(prefix)) out.add(word);
            if(out.size()>=3) break;
        }
        if(out.isEmpty() && prefix.length()>=2) out.add(before.substring(start));
        return new ArrayList<>(out).toArray(new String[0]);
    }
}
