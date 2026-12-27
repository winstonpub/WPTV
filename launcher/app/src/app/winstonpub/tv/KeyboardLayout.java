package app.winstonpub.tv;

/** Shared keyboard rows used by the input method and its settings preview. */
final class KeyboardLayout {
    static final String SHIFT="⇧", SHIFT_LOCK="⇧🔒", DELETE="⌫", SPACE="Пробел", DONE="Готово", MIC="Микрофон";
    static final String LEFT="◀", RIGHT="▶";
    static final int ACTION_WIDTH_DP=64;
    static final String[] CLIPBOARD={"Копировать","Вставить","Выделить всё",MIC};
    static boolean action(String label) {
        for(String action:CLIPBOARD) if(action.equals(label)) return true;
        return false;
    }
    static String[][] rows(boolean russian,boolean symbols,boolean shifted) {
        String[][] rows;
        if(symbols) rows=new String[][]{
            {"1","2","3","4","5","6","7","8","9","0","-","+"},
            {"@","#","$","%","&","*","(",")","/","\"","'"},
            {"!","?",":",";","=","_","[","]","{","}",DELETE}};
        else {
            String[] lines=russian?new String[]{"йцукенгшщзхъ","фывапролджэ","ячсмитьбю"}
                    :new String[]{"qwertyuiop","asdfghjkl","zxcvbnm"};
            rows=new String[3][];
            for(int r=0;r<3;r++) {
                int extra=r==2?2:0;
                rows[r]=new String[lines[r].length()+extra];
                int at=0;
                if(r==2) rows[r][at++]=SHIFT;
                for(char ch:lines[r].toCharArray())
                    rows[r][at++]=String.valueOf(shifted?Character.toUpperCase(ch):ch);
                if(r==2) rows[r][at]=DELETE;
            }
        }
        return new String[][]{rows[0],rows[1],rows[2],
            {symbols?"АБВ":"?123",russian?"ABC":"АБВ",LEFT,SPACE,RIGHT,",",".",DONE}};
    }
    private static String[] append(String[] row,String key) {
        String[] result=java.util.Arrays.copyOf(row,row.length+1); result[row.length]=key; return result;
    }
    static float weight(String key) {
        if(key.equals(SPACE)) return 2.8f;
        if(key.equals(DONE)) return 1.8f;
        if(key.equals(SHIFT) || key.equals(DELETE) || key.equals("?123") || key.equals("АБВ") || key.equals("ABC")) return 1.5f;
        return 1;
    }
}
