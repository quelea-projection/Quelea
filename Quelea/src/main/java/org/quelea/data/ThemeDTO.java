/* 
 * This file is part of Quelea, free projection software for churches.
 * 
 * 
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.quelea.data;

import java.util.List;
import java.util.ArrayList;
import java.io.File;
import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import org.quelea.data.db.model.TextShadow;
import org.quelea.data.db.model.Theme;
import org.quelea.services.utils.LoggerUtils;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.services.utils.SerializableColor;
import org.quelea.services.utils.SerializableDropShadow;
import org.quelea.services.utils.SerializableFont;
import org.quelea.services.utils.Utils;

/**
 * A theme data transfer object used to deliver theme data from DB to view layer
 * <p/>
 * @author Michael
 */
public class ThemeDTO implements Serializable {

    private static final Logger LOGGER = LoggerUtils.getLogger();
    public static final SerializableFont DEFAULT_FONT = new SerializableFont(Font.font("Noto Sans", FontWeight.BOLD, FontPosture.REGULAR, QueleaProperties.get().getMaxFontSize()));
    public static final Color DEFAULT_FONT_COLOR = Color.WHITE;
    public static final Color DEFAULT_TRANSLATE_FONT_COLOR = Color.WHITESMOKE;
    public static final SerializableDropShadow DEFAULT_SHADOW = new SerializableDropShadow(Color.BLACK, 0, 0, 2, 0, true);
    public static final ColourBackground DEFAULT_BACKGROUND = new ColourBackground(Color.BLACK);
    public static final ThemeDTO DEFAULT_THEME = new ThemeDTO(DEFAULT_FONT, DEFAULT_FONT_COLOR, DEFAULT_FONT, DEFAULT_TRANSLATE_FONT_COLOR, DEFAULT_BACKGROUND, DEFAULT_SHADOW, DEFAULT_FONT.getFont().getStyle().toLowerCase().contains("bold"), DEFAULT_FONT.getFont().getStyle().toLowerCase().contains("italic"), DEFAULT_FONT.getFont().getStyle().toLowerCase().contains("bold"), true, -1, 0);
    private final SerializableFont font;
    private final SerializableColor fontColor;
    private final SerializableFont translateFont;
    private final SerializableColor translateFontColor;
    private final Background background;
    private final SerializableDropShadow textShadow;
    private String themeName;
    private File file;
    private Boolean isFontBold = false;
    private Boolean isFontItalic = false;
    private Boolean isTranslateFontBold = false;
    private Boolean isTranslateFontItalic = false;
    private int textPosition = -1;
    private int textAlignment = 0;
    /**
     * The colours of the second, third and later translations shown at the
     * same time (bible versions), if they differ from the first. Versions
     * without a colour of their own use the last colour.
     */
    private final List<SerializableColor> moreTranslateFontColors = new ArrayList<>();

    /**
     * The size of the translation as a percentage of the main text, or 0 if
     * not set (older themes), in which case the translation is a few points
     * smaller than the main text.
     */
    private int translateFontSizePercent = 0;

    /**
     * Create a new theme with a specified font, font colour and background.
     * <p/>
     * @param font the font to use for the theme.
     * @param fontPaint the font colour to use for the theme.
     * @param background the background to use for the page.
     */
    public ThemeDTO(SerializableFont font, Color fontPaint, SerializableFont translatefont, Color translatefontPaint, Background background,
            SerializableDropShadow shadow, Boolean isFontBold, Boolean isFontItalic, Boolean isTranslateFontBold, Boolean isTranslateFontItalic,
            Integer textPosition, Integer textAlignment) {
        this.font = font;
        this.translateFont = translatefont;
        this.fontColor = new SerializableColor(fontPaint);
        this.translateFontColor = new SerializableColor(translatefontPaint);
        this.background = background;
        themeName = "";
        this.textShadow = shadow;
        this.isFontBold = isFontBold;
        this.isFontItalic = isFontItalic;
        this.isTranslateFontBold = isTranslateFontBold;
        this.isTranslateFontItalic = isTranslateFontItalic;
        this.textPosition = textPosition;
        this.textAlignment = textAlignment;
    }

    public int getTextPosition() {
        return textPosition;
    }

    public void setTextPosition(int textPosition) {
        this.textPosition = textPosition;
    }

    public int getTextAlignment() {
        return textAlignment;
    }

    /**
     * Get the size of the translation as a percentage of the size of the
     * main text.
     * <p/>
     * @return the percentage, or 0 if it isn't set.
     */
    public int getTranslateFontSizePercent() {
        return translateFontSizePercent;
    }

    /**
     * Set the size of the translation as a percentage of the size of the
     * main text.
     * <p/>
     * @param percent the percentage, or 0 to leave it unset.
     */
    public void setTranslateFontSizePercent(int percent) {
        this.translateFontSizePercent = Math.max(0, percent);
    }

    /**
     * Get the size to draw the translation at when the main text is drawn at
     * the given size.
     * <p/>
     * @param fontSize the size of the main text.
     * @return the size of the translation.
     */
    public double getTranslateFontSize(double fontSize) {
        if (translateFontSizePercent > 0) {
            return Math.max(1, fontSize * translateFontSizePercent / 100.0);
        }
        return Math.max(1, fontSize - QueleaProperties.get().getTranslationFontSizeOffset());
    }

    public void setTextAlignment(int textAlignment) {
        this.textAlignment = textAlignment;
    }

    /**
     * Get the file associated with this theme.
     * <p/>
     * @return the theme file, or null if one hasn't been set.
     */
    public File getFile() {
        return file;
    }

    /**
     * Set the file associated with this theme.
     * <p/>
     * @param file the file to set as the theme file.
     */
    public void setFile(File file) {
        this.file = file;
    }

    /**
     * Get the name of the theme.
     * <p/>
     * @return the name of the theme.
     */
    public String getThemeName() {
        return themeName;
    }

    /**
     * Set the theme name.
     * <p/>
     * @param themeName the theme name.
     */
    public void setThemeName(String themeName) {
        this.themeName = themeName;
    }

    /**
     * Get the background of the theme.
     * <p/>
     * @return the theme background.
     */
    public Background getBackground() {
        return background;
    }

    /**
     * Get the font of the theme.
     * <p/>
     * @return the theme font.
     */
    public Font getFont() {
        if (font == null) {
            return null;
        }
        return font.getFont();
    }

    /**
     * Get the translate font of the theme.
     * <p/>
     * @return the translate theme font.
     */
    public Font getTranslateFont() {
        if (translateFont == null) {
            return null;
        }
        return translateFont.getFont();
    }

    /**
     * Get the font in its raw serializable form.
     * <p>
     * @return the serializable font.
     */
    public SerializableFont getSerializableFont() {
        return font;
    }

    /**
     * Get the translate font in its raw serializable form.
     * <p>
     * @return the translate serializable font.
     */
    public SerializableFont getTranslateSerializableFont() {
        return translateFont;
    }

    /**
     * Get the paint of the font.
     * <p/>
     * @return the theme font paint.
     */
    public Color getFontPaint() {
        if (fontColor == null) {
            return null;
        }
        return fontColor.getColor();
    }

    /**
     * Get the paint of the translate font.
     * <p/>
     * @return the theme translate font paint.
     */
    public Color getTranslateFontPaint() {
        if (translateFontColor == null) {
            return null;
        }
        return translateFontColor.getColor();
    }

    /**
     * Get the colour of a translation when several are shown at the same
     * time (such as bible versions.) A translation without a colour of its
     * own has the colour of the one before it, so with one colour they all
     * have that colour.
     * <p/>
     * @param index which translation: 0 for the first.
     * @return the colour of that translation.
     */
    public Color getTranslateFontPaint(int index) {
        if (index <= 0 || moreTranslateFontColors.isEmpty()) {
            return getTranslateFontPaint();
        }
        return moreTranslateFontColors.get(Math.min(index, moreTranslateFontColors.size()) - 1).getColor();
    }

    /**
     * Get the colours of the second and later translations.
     * <p/>
     * @return the colours, which may be empty.
     */
    public List<Color> getMoreTranslateFontPaints() {
        List<Color> ret = new ArrayList<>();
        for (SerializableColor colour : moreTranslateFontColors) {
            ret.add(colour.getColor());
        }
        return ret;
    }

    /**
     * Set the colours of the second and later translations.
     * <p/>
     * @param colours the colours, or an empty list (or null) to show all
     * translations in the first translation colour.
     */
    public void setMoreTranslateFontPaints(List<Color> colours) {
        moreTranslateFontColors.clear();
        if (colours != null) {
            for (Color colour : colours) {
                if (colour != null) {
                    moreTranslateFontColors.add(new SerializableColor(colour));
                }
            }
        }
    }

    /**
     * Get the colours of the second and later translations as text, for
     * storing.
     * <p/>
     * @return the colours separated by commas, or an empty string.
     */
    public String getMoreTranslateFontPaintsString() {
        StringBuilder ret = new StringBuilder();
        for (SerializableColor colour : moreTranslateFontColors) {
            if (ret.length() > 0) {
                ret.append(',');
            }
            ret.append(colour.toString());
        }
        return ret.toString();
    }

    /**
     * Set the colours of the second and later translations from text stored
     * by {@link #getMoreTranslateFontPaintsString()}.
     * <p/>
     * @param colours the colours separated by commas, or null or empty.
     */
    public void setMoreTranslateFontPaintsString(String colours) {
        List<Color> list = new ArrayList<>();
        if (colours != null) {
            for (String colour : colours.split(",")) {
                if (!colour.trim().isEmpty()) {
                    list.add(Utils.parseColour(colour.trim()));
                }
            }
        }
        setMoreTranslateFontPaints(list);
    }

    /**
     * Determine if this theme is equal to another object.
     * <p/>
     * @param obj the other object.
     * @return true if the two objects are meaningfully equal, false otherwise.
     */
    public boolean equals(Object obj, boolean ignoreName, boolean ignoreFontSize) {
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        final ThemeDTO other = (ThemeDTO) obj;
        return fontsEqual(font, other.font, ignoreFontSize)
                && Objects.equals(fontColor, other.fontColor)
                && fontsEqual(translateFont, other.translateFont, ignoreFontSize)
                && Objects.equals(translateFontColor, other.translateFontColor)
                && Objects.equals(background, other.background)
                && Objects.equals(textShadow, other.textShadow)
                && Objects.equals(isFontBold, other.isFontBold)
                && Objects.equals(isFontItalic, other.isFontItalic)
                && Objects.equals(isTranslateFontBold, other.isTranslateFontBold)
                && Objects.equals(isTranslateFontItalic, other.isTranslateFontItalic)
                && textPosition == other.textPosition
                && textAlignment == other.textAlignment
                && moreTranslateFontColors.equals(other.moreTranslateFontColors)
                && translateFontSizePercent == other.translateFontSizePercent
                && (ignoreName || Objects.equals(themeName, other.themeName));
    }

    private static boolean fontsEqual(SerializableFont first, SerializableFont second, boolean ignoreSize) {
        // SerializableFont compares family and size; the explicit bold and
        // italic flags above determine how both the editor and renderer draw it.
        return first == second || (first != null && first.equals(second, ignoreSize));
    }

    @Override
    public boolean equals(Object obj) {
        return equals(obj, false, false);
    }

    public boolean equalsIgnoreNameAndFontSize(ThemeDTO obj) {
        return equals(obj, true, true);
    }

    /**
     * Determine a hashcode for this theme.
     * <p/>
     * @return the theme's hashcode.
     */
    @Override
    public int hashCode() {
        // Name and layout are mutable; exclude them so editing a theme does
        // not change the hash of a song that already contains that theme.
        return Objects.hash(font, fontColor, translateFont, translateFontColor, background,
                textShadow, isFontBold, isFontItalic, isTranslateFontBold, isTranslateFontItalic);
    }

    /**
     * Get a string representation of this theme for storing in the database.
     * <p/>
     * @return the string to store in the database.
     */
    public Theme getTheme() {
        String backgroundColor = "";
        String backgroundVideo = "";
        String backgroundImage = "";
        boolean vidStretch = false;
        if (background instanceof VideoBackground) {
            backgroundVideo = background.getString();
            vidStretch = ((VideoBackground) background).getStretch();
        } else if (background instanceof ImageBackground) {
            backgroundImage = background.getString();
        } else if (background instanceof ColourBackground) {
            backgroundColor = background.getString();
        }
        final TextShadow shadow = new TextShadow(textShadow.getColor().toString(),
                textShadow.getOffsetX(), textShadow.getOffsetY(), textShadow.getRadius(), textShadow.getSpread(), textShadow.getUse());
        final Theme theme = new Theme(themeName, font.getFont().getName(), fontColor.toString(), translateFont.getFont().getName(), translateFontColor.toString(), backgroundColor,
                backgroundVideo, backgroundImage, shadow, isFontBold, isFontItalic, isTranslateFontBold, isTranslateFontItalic, vidStretch, textPosition, textAlignment);
        theme.setTranslateFontColours(getMoreTranslateFontPaintsString());
        theme.setTranslateFontSize(translateFontSizePercent);
        return theme;
    }

    /**
     * Get a themeDTO from a Theme which is DB table mapping
     * <p/>
     */
    public static ThemeDTO getDTO(Theme theme) {
        SerializableFont font = new SerializableFont(new Font(theme.getFontname(), QueleaProperties.get().getMaxFontSize()));
        SerializableFont translateFont = new SerializableFont(new Font(theme.getTranslateFontname(), QueleaProperties.get().getMaxFontSize()));
        Background background;
        if (!theme.getBackgroundcolour().isEmpty()) {
            background = new ColourBackground(Utils.parseColour(theme.getBackgroundcolour()));
        } else if (!theme.getBackgroundimage().isEmpty()) {
            background = new ImageBackground(theme.getBackgroundimage());
        } else if (!theme.getBackgroundvid().isEmpty()) {
            background = new VideoBackground(theme.getBackgroundvid(), theme.getVideoStretch());
        } else {
            background = new ColourBackground(Color.BLACK);
        }
        TextShadow givenShadow = theme.getTextShadow();
        SerializableDropShadow shadow = new SerializableDropShadow(Utils.parseColour(givenShadow.getShadowColor()),
                givenShadow.getOffsetX(), givenShadow.getOffsetY(), givenShadow.getRadius(), givenShadow.getSpread(), givenShadow.getUse());
        ThemeDTO ret = new ThemeDTO(font, Utils.parseColour(theme.getFontcolour()), translateFont, Utils.parseColour(theme.getTranslateFontcolour()),
                background, shadow, theme.isFontBold(), theme.isFontItalic(), theme.isTranslateFontBold(), theme.isTranslateFontItalic(), theme.getTextPosition(), theme.getTextAlignment());
        ret.themeName = theme.getName();
        ret.setMoreTranslateFontPaintsString(theme.getTranslateFontColours());
        ret.setTranslateFontSizePercent(theme.getTranslateFontSize());
        return ret;
    }

    public SerializableDropShadow getShadow() {
        return textShadow;
    }

    /**
     * Presents theme as string representation //
     * <p/>
     * @todo move to SimpleXML framework.
     * @return theme as string representation
     */
    public String asString() {
        StringBuilder ret = new StringBuilder();
        ret.append("fontname:").append(font.getFont().getFamily());
        ret.append("$translatefontname:").append(translateFont.getFont().getFamily());
        ret.append("$fontcolour:").append(fontColor.toString());
        ret.append("$translatefontcolour:").append(translateFontColor.toString());
        if (!moreTranslateFontColors.isEmpty()) {
            ret.append("$translatefontcolours:").append(getMoreTranslateFontPaintsString());
        }
        if (!themeName.isEmpty()) {
            int dollar = themeName.indexOf('$');
            if (dollar < 0) {
                ret.append("$themename:").append(themeName);
            } else {
                // Older readers ignore the encoded field and can still show
                // the part of the name before the first delimiter.
                if (dollar > 0) {
                    ret.append("$themename:").append(themeName, 0, dollar);
                }
                ret.append("$themename64:").append(Base64.getEncoder()
                        .encodeToString(themeName.getBytes(StandardCharsets.UTF_8)));
            }
        }
        ret.append("$isFontBold:").append(isFontBold);
        ret.append("$isFontItalic:").append(isFontItalic);
        ret.append("$isTranslateFontBold:").append(isTranslateFontBold);
        ret.append("$isTranslateFontItalic:").append(isTranslateFontItalic);
        if (translateFontSizePercent > 0) {
            ret.append("$translatefontsize:").append(translateFontSizePercent);
        }
        if (background instanceof VideoBackground) {
            ret.append("$backgroundvideo:").append(((VideoBackground) background).getString());
            ret.append("$vidstretch:").append(((VideoBackground) background).getStretch());
        } else if (background instanceof ImageBackground) {
            ret.append("$backgroundimage:").append(((ImageBackground) background).getString());
        } else if (background instanceof ColourBackground) {
            ret.append("$backgroundcolour:").append(((ColourBackground) background).getString());
        }
        ret.append("$shadowcolor:").append(textShadow.getColor().toString());
        ret.append("$shadowX:").append(textShadow.getOffsetX());
        ret.append("$shadowY:").append(textShadow.getOffsetY());
        ret.append("$shadowradius:").append(textShadow.getRadius());
        ret.append("$shadowspread:").append(textShadow.getSpread());
        ret.append("$shadowuse:").append(textShadow.getUse());
        ret.append("$textposition:").append(textPosition);
        ret.append("$textalignment:").append(textAlignment);
        return ret.toString();
    }

    public String asXMLString() {
        return Utils.escapeXML(asString());
    }

    /**
     * Create Theme DTO form its String representation
     * <p/>
     * @param content Theme String representation
     * @return theme DTO
     */
    public static ThemeDTO fromString(String content, Map<String, String> fileChanges) {
        if (content == null || content.isEmpty()) {
            return ThemeDTO.DEFAULT_THEME;
        }
        String fontname = "";
        String fontcolour = "";
        String translatefontname = "";
        String translatefontcolour = "";
        String isFontBold = "";
        String isFontItalic = "";
        String isTranslateFontBold = "";
        String isTranslateFontItalic = "";
        String backgroundcolour = "";
        String backgroundvid = "";
        String backgroundimage = "";
        String themeName = "";
        String encodedThemeName = null;
        String shadowColor = "";
        String shadowRadius = "2";
        String shadowSpread = "0";
        String shadowUse = "true";
        String shadowOffsetX = "0";
        String shadowOffsetY = "0";
        String vidStretch = "false";
        String textPosition = "-1";
        String textAlignment = "0";
        String moreTranslateFontColours = "";
        String translateFontSize = "0";
        for (String part : content.split("\\$")) {
            if (!part.contains(":")) {
                continue;
            }
            String[] parts = part.split(":", 2);
            if (parts[0].equalsIgnoreCase("fontname")) {
                fontname = parts[1];
            } else if (parts[0].equalsIgnoreCase("fontcolour")) {
                fontcolour = parts[1];
            } else if (parts[0].equalsIgnoreCase("translatefontname")) {
                translatefontname = parts[1];
            } else if (parts[0].equalsIgnoreCase("translatefontcolour")) {
                translatefontcolour = parts[1];
            } else if (parts[0].equalsIgnoreCase("isFontBold")) {
                isFontBold = parts[1];
            } else if (parts[0].equalsIgnoreCase("isTranslateFontBold")) {
                isTranslateFontBold = parts[1];
            } else if (parts[0].equalsIgnoreCase("isTranslateFontItalic")) {
                isTranslateFontItalic = parts[1];
            } else if (parts[0].equalsIgnoreCase("isFontItalic")) {
                isFontItalic = parts[1];
            } else if (parts[0].equalsIgnoreCase("backgroundcolour")) {
                backgroundcolour = parts[1];
            } else if (parts[0].equalsIgnoreCase("backgroundimage")) {
                String potentialSwap = fileChanges.get(new File(parts[1]).getAbsolutePath());
                if (potentialSwap != null && new File(potentialSwap).exists()) {
                    backgroundimage = potentialSwap;
                } else {
                    backgroundimage = parts[1];
                }
            } else if (parts[0].equalsIgnoreCase("backgroundvideo")) {
                String potentialSwap = fileChanges.get(new File(parts[1]).getAbsolutePath());
                if (potentialSwap != null && new File(potentialSwap).exists()) {
                    backgroundvid = potentialSwap;
                } else {
                    backgroundvid = parts[1];
                }
            } else if (parts[0].equalsIgnoreCase("themename")) {
                themeName = parts[1];
            } else if (parts[0].equalsIgnoreCase("themename64")) {
                encodedThemeName = parts[1];
            } else if (parts[0].equalsIgnoreCase("shadowcolor")) {
                shadowColor = parts[1];
            } else if (parts[0].equalsIgnoreCase("shadowradius")) {
                shadowRadius = parts[1];
            } else if (parts[0].equalsIgnoreCase("shadowspread")) {
                shadowSpread = parts[1];
            } else if (parts[0].equalsIgnoreCase("shadowuse")) {
                shadowUse = parts[1];
            } else if (parts[0].equalsIgnoreCase("vidstretch")) {
                vidStretch = parts[1];
            } else if (parts[0].equalsIgnoreCase("textposition")) {
                textPosition = parts[1];
            } else if (parts[0].equalsIgnoreCase("textalignment")) {
                textAlignment = parts[1];
            } else if (parts[0].equalsIgnoreCase("translatefontcolours")) {
                moreTranslateFontColours = parts[1];
            } else if (parts[0].equalsIgnoreCase("translatefontsize")) {
                translateFontSize = defaultIfEmpty(parts[1], "0");
            } else if (parts[0].equalsIgnoreCase("shadowX")) {
                shadowOffsetX = defaultIfEmpty(parts[1], "0");
            } else if (parts[0].equalsIgnoreCase("shadowY")) {
                shadowOffsetY = defaultIfEmpty(parts[1], "0");
            }
        }
        if (encodedThemeName != null) {
            try {
                byte[] bytes = Base64.getDecoder().decode(encodedThemeName);
                themeName = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            } catch (IllegalArgumentException | CharacterCodingException ex) {
                LOGGER.log(Level.WARNING, "Invalid encoded theme name; using legacy name", ex);
            }
        }
        Font sysFont = Font.font(fontname,
                Boolean.parseBoolean(isFontBold) ? FontWeight.BOLD : FontWeight.NORMAL,
                Boolean.parseBoolean(isFontItalic) ? FontPosture.ITALIC : FontPosture.REGULAR,
                QueleaProperties.get().getMaxFontSize());
        SerializableFont font = new SerializableFont(sysFont);
        Font sysTranslateFont = Font.font(translatefontname,
                Boolean.parseBoolean(isTranslateFontBold) ? FontWeight.BOLD : FontWeight.NORMAL,
                Boolean.parseBoolean(isTranslateFontItalic) ? FontPosture.ITALIC : FontPosture.REGULAR,
                QueleaProperties.get().getMaxFontSize());
        SerializableFont translateFont = new SerializableFont(sysTranslateFont);
        Background background;
        if (!backgroundcolour.trim().isEmpty()) {
            background = new ColourBackground(Utils.parseColour(backgroundcolour));
        } else if (!backgroundimage.trim().isEmpty()) {
            background = new ImageBackground(backgroundimage);
        } else if (!backgroundvid.trim().isEmpty()) {
            background = new VideoBackground(backgroundvid, Boolean.parseBoolean(vidStretch));
        } else {
            LOGGER.log(Level.WARNING, "WARNING: Unhandled or empty background, using default background. Raw content: " + content, new RuntimeException("DEBUG EXCEPTION FOR STACK TRACE"));
            background = ThemeDTO.DEFAULT_BACKGROUND;
        }
        SerializableDropShadow shadow = new SerializableDropShadow(Utils.parseColour(shadowColor), Double.parseDouble(shadowOffsetX), Double.parseDouble(shadowOffsetY), Double.parseDouble(shadowRadius), Double.parseDouble(shadowSpread), Boolean.parseBoolean(shadowUse));
        ThemeDTO ret = new ThemeDTO(font, Utils.parseColour(fontcolour), translateFont, Utils.parseColour(translatefontcolour),
                background, shadow, Boolean.valueOf(isFontBold), Boolean.valueOf(isFontItalic),
                Boolean.valueOf(isTranslateFontBold), Boolean.valueOf(isTranslateFontItalic), Integer.parseInt(textPosition), Integer.parseInt(textAlignment.trim()));
        ret.themeName = themeName;
        ret.setMoreTranslateFontPaintsString(moreTranslateFontColours);
        try {
            ret.setTranslateFontSizePercent(Integer.parseInt(translateFontSize.trim()));
        } catch (NumberFormatException ex) {
            LOGGER.log(Level.WARNING, "Invalid translation size in theme: " + translateFontSize);
        }
        return ret;
    }

    /**
     * Return a set value if the given string is empty.
     * <p/>
     * @param val the string to check.
     * @param defaultVal the value to return if the string is empty.
     * @return val, or defaultVal if the string is empty (or just whitespace.)
     */
    private static String defaultIfEmpty(String val, String defaultVal) {
        if (val == null) {
            return defaultVal;
        }
        if (val.trim().isEmpty()) {
            return defaultVal;
        }
        return val;
    }

    /**
     * @return the italic
     */
    public boolean isItalic() {
        return isFontItalic;
    }

    /**
     * @return the bold
     */
    public boolean isBold() {
        return isFontBold;
    }

    /**
     * @return the italic
     */
    public boolean isTranslateItalic() {
        return isTranslateFontItalic;
    }

    /**
     * @return the bold
     */
    public boolean isTranslateBold() {
        return isTranslateFontBold;
    }

    @Override
    public String toString() {
        return themeName;
    }
}
