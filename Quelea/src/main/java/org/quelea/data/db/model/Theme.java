package org.quelea.data.db.model;

import javax.persistence.CascadeType;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.ManyToOne;
import javax.persistence.Table;
import org.quelea.data.ThemeDTO;

/**
 * theme table mapping
 * <p>
 * @author tomaszpio@gmail.com
 */
@Entity
@Table(name = "theme")
public class Theme {

    private static final int STRING_LENGTH = DBConstants.STRING_LENGTH;
    private Long id;
    private String name;
    private String fontname;
    private String fontcolour;
    private String translateFontname;
    private String translateFontcolour;
    private String backgroundcolour;
    private String backgroundvid;
    private String backgroundimage;
    private Boolean fontBold;
    private Boolean fontItalic;
    private Boolean translateFontBold;
    private Boolean translateFontItalic;
    private Boolean videoStretch;
    private Integer textPosition;
    private Integer textAlignment;
    private String translateFontColours;
    private Integer translateFontSize;
    private TextShadow textShadow = new TextShadow();

    public Theme() {
    }

    public Theme(String name, String fontname, String fontcolour, String translateFontname, String translateFontcolour,
            String backgroundcolour, String backgroundvid, String backgroundimage,
            TextShadow shadow, boolean isFontBold, boolean isFontitalic, boolean isTranslateFontBold, boolean isTranslateFontitalic, boolean videoStretch, int textPosition, int textAlignment) {
        this.name = name;
        this.fontname = fontname;
        this.fontcolour = fontcolour;
        this.translateFontname = translateFontname;
        this.translateFontcolour = translateFontcolour;
        this.backgroundcolour = backgroundcolour;
        this.backgroundvid = backgroundvid;
        this.backgroundimage = backgroundimage;
        this.textShadow = shadow;
        this.fontBold = isFontBold;
        this.fontItalic = isFontitalic;
        this.translateFontBold = isTranslateFontBold;
        this.translateFontItalic = isTranslateFontitalic;
        this.videoStretch = videoStretch;
        this.textPosition = textPosition;
        this.textAlignment = textAlignment;
    }

    public Theme(Theme theme) {
        this.id = null;
        this.name = theme.name;
        this.fontname = theme.fontname;
        this.fontcolour = theme.fontcolour;
        this.translateFontname = theme.translateFontname;
        this.translateFontcolour = theme.translateFontcolour;
        this.backgroundcolour = theme.backgroundcolour;
        this.backgroundvid = theme.backgroundvid;
        this.backgroundimage = theme.backgroundimage;
        this.textShadow = new TextShadow(theme.textShadow);
        this.fontBold = theme.fontBold;
        this.fontItalic = theme.fontItalic;
        this.translateFontBold = theme.translateFontBold;
        this.translateFontItalic = theme.translateFontItalic;
        this.videoStretch = theme.videoStretch;
        this.textPosition = theme.textPosition;
        this.textAlignment = theme.textAlignment;
        this.translateFontColours = theme.translateFontColours;
        this.translateFontSize = theme.translateFontSize;
    }

    /**
     * @return the id
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, unique = true)
    public Long getId() {
        return id;
    }

    /**
     * @param id the id to set
     */
    public void setId(Long id) {
        this.id = id;
    }

    /**
     * @return the name
     */
    @Column(name = "name", nullable = false, length = STRING_LENGTH)
    public String getName() {
        return name;
    }

    /**
     * @param name the name to set
     */
    public void setName(String name) {
        this.name = name;
    }

    @Column(name = "videoStretch")
    public Boolean getVideoStretch() {
        if(videoStretch == null) {
            return false;
        }
        return videoStretch;
    }
    
    public void setVideoStretch(Boolean videoStretch) {
        this.videoStretch = videoStretch;
    }
    
    @Column(name="textPosition")
    public Integer getTextPosition() {
        if(textPosition==null) {
            return -1;
        }
        return textPosition;
    }
    
    public void setTextPosition(Integer textPosition) {
        this.textPosition = textPosition;
    }
    
    @Column(name="textAlignment")
    public Integer getTextAlignment() {
        if(textAlignment==null) {
            return 0;
        }
        return textAlignment;
    }
    
    public void setTextAlignment(Integer textAlignment) {
        this.textAlignment = textAlignment;
    }

    /**
     * @return the colours of the second and later translations shown at the
     * same time, separated by commas, or an empty string.
     */
    @Column(name = "translateFontColours", length = STRING_LENGTH)
    public String getTranslateFontColours() {
        if (translateFontColours == null) {
            return "";
        }
        return translateFontColours;
    }

    public void setTranslateFontColours(String translateFontColours) {
        this.translateFontColours = translateFontColours;
    }

    /**
     * @return the size of the translation as a percentage of the main text,
     * or 0 if it isn't set.
     */
    @Column(name = "translateFontSize")
    public Integer getTranslateFontSize() {
        if (translateFontSize == null) {
            return 0;
        }
        return translateFontSize;
    }

    public void setTranslateFontSize(Integer translateFontSize) {
        this.translateFontSize = translateFontSize;
    }

    /**
     * @return the fontname
     */
    @Column(name = "fontname", length = STRING_LENGTH)
    public String getFontname() {
        return fontname;
    }

    /**
     * @param fontname the fontname to set
     */
    public void setFontname(String fontname) {
        this.fontname = fontname;
    }

    /**
     * @return the fontcolour
     */
    @Column(name = "fontcolour", length = STRING_LENGTH)
    public String getFontcolour() {
        return fontcolour;
    }

    /**
     * @param fontcolour the fontcolour to set
     */
    public void setFontcolour(String fontcolour) {
        this.fontcolour = fontcolour;
    }

    /**
     * @return the translatefontname
     */
    @Column(name = "translatefontname", length = STRING_LENGTH)
    public String getTranslateFontname() {
        return translateFontname;
    }

    /**
     * @param translateFontname the translatefontname to set
     */
    public void setTranslateFontname(String translateFontname) {
        this.translateFontname = translateFontname;
    }

    /**
     * @return the translatefontcolour
     */
    @Column(name = "translatefontcolour", length = STRING_LENGTH)
    public String getTranslateFontcolour() {
        return translateFontcolour;
    }

    /**
     * @param translateFontcolour the fontcolour to set
     */
    public void setTranslateFontcolour(String translateFontcolour) {
        this.translateFontcolour = translateFontcolour;
    }

    /**
     * @return the backgroundcolour
     */
    @Column(name = "backgroundcolor", length = STRING_LENGTH)
    public String getBackgroundcolour() {
        return backgroundcolour;
    }

    /**
     * @param backgroundcolour the backgroundcolour to set
     */
    public void setBackgroundcolour(String backgroundcolour) {
        this.backgroundcolour = backgroundcolour;
    }

    /**
     * @return the backgroundvid
     */
    @Column(name = "backgroundvid", length = STRING_LENGTH)
    public String getBackgroundvid() {
        return backgroundvid;
    }

    /**
     * @param backgroundvid the backgroundvid to set
     */
    public void setBackgroundvid(String backgroundvid) {
        this.backgroundvid = backgroundvid;
    }

    /**
     * @return the backgroundimage
     */
    @Column(name = "backgroundimage", length = STRING_LENGTH)
    public String getBackgroundimage() {
        return backgroundimage;
    }

    /**
     * @param backgroundimage the backgroundimage to set
     */
    public void setBackgroundimage(String backgroundimage) {
        this.backgroundimage = backgroundimage;
    }

    /**
     * @return the shadow
     */
    @ManyToOne(cascade = CascadeType.ALL)
    public TextShadow getTextShadow() {
        return textShadow;
    }

    /**
     * @param textShadow the shadow to set
     */
    public void setTextShadow(TextShadow textShadow) {
        this.textShadow = textShadow;
    }

    /**
     * @return the isFontBold
     */
    @Column(name = "isfontbold")
    public Boolean isFontBold() {
        return fontBold == null ? false : fontBold;
    }

    /**
     * @param isFontBold the isFontBold to set
     */
    public void setFontBold(Boolean isFontBold) {
        this.fontBold = isFontBold;
    }

    /**
     * @return the isFontItalic
     */
    @Column(name = "isfontitalic")
    public Boolean isFontItalic() {
        return fontItalic == null ? false : fontItalic;
    }

    /**
     * @param isFontItalic the isFontItalic to set
     */
    public void setFontItalic(Boolean isFontItalic) {
        this.fontItalic = isFontItalic;
    }

    /**
     * @return the isFontBold
     */
    @Column(name = "istranslatefontbold")
    public Boolean isTranslateFontBold() {
        return translateFontBold == null ? false : translateFontBold;
    }

    /**
     * @param translateFontBold the isFontBold to set
     */
    public void setTranslateFontBold(Boolean translateFontBold) {
        this.translateFontBold = translateFontBold;
    }

    /**
     * @return the isFontItalic
     */
    @Column(name = "istranslatefontitalic")
    public Boolean isTranslateFontItalic() {
        return translateFontItalic == null ? false : translateFontItalic;
    }

    /**
     * @param translateFontItalic the isFontItalic to set
     */
    public void setTranslateFontItalic(Boolean translateFontItalic) {
        this.translateFontItalic = translateFontItalic;
    }

    @Override
    public String toString() {
        return ThemeDTO.getDTO(this).asString();
    }
}
