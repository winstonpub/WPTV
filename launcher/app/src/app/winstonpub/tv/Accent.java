package app.winstonpub.tv;

final class Accent {
    static final int[] FILL = {0xFF174E52, 0xFF493366, 0xFF342653, 0xFF155044,
            0xFF234779, 0xFF185264, 0xFF673348, 0xFF65394F, 0xFF65461E, 0xFF65342C, 0xFF33406D, 0xFF40532A};
    static final int[] EDGE = {0xFF61DCC5, 0xFFBE9AF4, 0xFF9E80DB, 0xFF75D9AF,
            0xFF8BB9FF, 0xFF70D5F0, 0xFFF49CC5, 0xFFFFA8BD, 0xFFFFC266, 0xFFFF9C82, 0xFFA8B5FF, 0xFFB4DB83};
    static final String[] NAMES = {"Turquoise", "Purple", "Deep violet", "Sea green", "Blue", "Sky blue",
            "Pink", "Rose", "Amber", "Coral", "Indigo", "Olive"};
    static int glow(int i) { return FILL[i]; }
    private Accent() {}
}
