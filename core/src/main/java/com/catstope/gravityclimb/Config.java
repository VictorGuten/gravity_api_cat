package com.catstope.gravityclimb;

/**
 * Единица измерения мода. Все настраиваемые числа физики с 26.12 - в Settings (меню мода и файлы toml).
 * The unit of measure of the mod. All adjustable physics numbers live in Settings (mod menu and toml files) since 26.12.
 */
public final class Config {
    private Config() {}

    /**
     * Ширина обычного игрока. Это не размер хитбокса, а «линейка»: расстояния в Settings заданы для игрока такой ширины, и код
     * делит на неё настоящую ширину, поэтому маленькие и большие модели (Pehkui) ведут себя одинаково. Не настраивается:
     * другое число исказило бы сразу все остальные.
     * Width of a normal player. Not the hitbox size but a "ruler": distances in Settings are given for this width, and the code
     * divides the real width by it, so that small and big models (Pehkui) behave the same. Not adjustable: another number
     * would distort all the others.
     */
    public static final float CLIMB_BOX_SIZE = 0.6F;
}
