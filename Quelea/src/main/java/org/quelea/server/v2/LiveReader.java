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
package org.quelea.server.v2;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import org.quelea.data.displayable.AudioDisplayable;
import org.quelea.data.displayable.Displayable;
import org.quelea.data.displayable.ImageGroupDisplayable;
import org.quelea.data.displayable.IndexedDisplayable;
import org.quelea.data.displayable.PdfDisplayable;
import org.quelea.data.displayable.PresentationDisplayable;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.data.displayable.TextDisplayable;
import org.quelea.data.displayable.TextSection;
import org.quelea.data.displayable.TimerDisplayable;
import org.quelea.data.displayable.VideoDisplayable;
import org.quelea.windows.main.LivePanel;
import org.quelea.windows.main.MainPanel;
import org.quelea.windows.main.LivePreviewPanel;
import org.quelea.windows.main.toolbars.MainToolbar;
import org.quelea.windows.multimedia.MultimediaControls;

/**
 * Reads Quelea's live state and schedule. Must be called on the FX thread.
 */
final class LiveReader {

    private final MainPanel mainPanel;
    private final MainToolbar toolbar;
    private final ItemIds ids;
    private final LongSupplier scheduleRevision;

    LiveReader(MainPanel mainPanel, MainToolbar toolbar, ItemIds ids, LongSupplier scheduleRevision) {
        this.mainPanel = mainPanel;
        this.toolbar = toolbar;
        this.ids = ids;
        this.scheduleRevision = scheduleRevision;
    }

    LiveState state() {
        LivePanel lp = mainPanel.getLivePanel();
        Displayable d = lp.getDisplayable();
        return new LiveState(
                liveItemId(),
                ItemText.title(d),
                ItemTypes.of(d),
                sectionIndex(),
                sectionCount(),
                lp.getLogoed(),
                lp.getBlacked(),
                lp.getCleared(),
                d != null && d.supportClear(),
                toolbar.recordingProperty().get(),
                scheduleRevision.getAsLong(),
                media());
    }

    /**
     * @return the playback of the live video, audio file or timer, or null.
     */
    LiveState.Media media() {
        LivePanel lp = mainPanel.getLivePanel();
        Displayable d = lp.getDisplayable();
        if (d instanceof VideoDisplayable) {
            return multimedia("video", lp.getVideoPanel().getControls());
        }
        if (d instanceof AudioDisplayable) {
            return multimedia("audio", lp.getAudioPanel().getControls());
        }
        if (d instanceof TimerDisplayable) {
            return new LiveState.Media("timer", lp.getTimerPanel().runningProperty().get(), null, null, false);
        }
        return null;
    }

    private static LiveState.Media multimedia(String kind, MultimediaControls controls) {
        // The slider's value, not a query to the player: asking GStreamer
        // from the FX thread can hang Quelea (see VidDisplay).
        double position = Math.round(controls.getPosition() * 1000) / 1000.0;
        return new LiveState.Media(kind, controls.playingProperty().get(), controls.loopProperty().get(), position,
                controls.isSeekable());
    }

    ScheduleSnapshot schedule() {
        String live = liveItemId();
        String preview = itemId(mainPanel.getPreviewPanel());
        List<IndexedDisplayable> items = mainPanel.getSchedulePanel().getScheduleList().getItems();
        List<String> itemIds = scheduleIds();
        List<ScheduleSnapshot.Entry> entries = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            Displayable d = items.get(i).displayable();
            String id = itemIds.get(i);
            entries.add(new ScheduleSnapshot.Entry(id, ItemTypes.of(d), ItemText.title(d), id.equals(live), id.equals(preview)));
        }
        return new ScheduleSnapshot(scheduleRevision.getAsLong(), entries);
    }

    /**
     * The stable IDs of the individual schedule occurrences, in order.
     *
     * @return one id per schedule item.
     */
    List<String> scheduleIds() {
        List<String> result = new ArrayList<>();
        for (IndexedDisplayable item : mainPanel.getSchedulePanel().getScheduleList().getItems()) {
            result.add(ids.idForOccurrence(item));
        }
        return result;
    }

    String liveItemId() {
        return itemId(mainPanel.getLivePanel());
    }

    private String itemId(LivePreviewPanel panel) {
        IndexedDisplayable item = panel.getScheduleItem();
        return item == null ? ids.idFor(panel.getDisplayable()) : ids.idForOccurrence(item);
    }

    /**
     * @param itemId a schedule item id.
     * @return the item's position in the schedule, or -1.
     */
    int indexOfId(String itemId) {
        return itemId == null ? -1 : scheduleIds().indexOf(itemId);
    }

    LiveSections sections() {
        LivePanel lp = mainPanel.getLivePanel();
        Displayable d = lp.getDisplayable();
        List<LiveSections.Section> sections = new ArrayList<>();
        if (d instanceof TextDisplayable) {
            // The live list, not getSections(): its entries are what the
            // section index counts.
            for (TextSection section : lp.getLyricsPanel().getLyricsList().getItems()) {
                List<String> lines = lines(section.getText(false, false));
                List<String> chordLines = lines(section.getText(true, false));
                // Bible passages carry HTML for verse numbers.
                sections.add(new LiveSections.Section(section.getTitle(), lines,
                        chordLines.equals(lines) ? null : chordLines));
            }
        } else {
            for (int i = 0; i < sectionCount(); i++) {
                sections.add(new LiveSections.Section(null, List.of(), null));
            }
        }
        // The occurrence can be replaced without changing its ID. Include
        // the displayed object as well as the section text in the version.
        return LiveSections.forSource(liveItemId(), sectionIndex(), sections, ids.idFor(d));
    }

    /** Read all public live fields in one uninterrupted FX-thread operation. */
    PublicLive publicLive() {
        return PublicLive.from(state(), sections(), translations(), LiveText.get(), bibleSlide());
    }

    /**
     * @return the live song's translations of the live section, by
     * translation name; empty for anything else.
     */
    Map<String, List<String>> translations() {
        LivePanel lp = mainPanel.getLivePanel();
        if (!(lp.getDisplayable() instanceof SongDisplayable song) || song.getTranslations() == null) {
            return Map.of();
        }
        int index = sectionIndex();
        Map<String, List<String>> result = new java.util.TreeMap<>();
        for (String language : song.getTranslations().keySet()) {
            String section = song.getTranslationSection(language, index);
            if (section != null) {
                result.put(language, ItemText.lyricLines(section));
            }
        }
        return result;
    }

    /**
     * @return the verses on the live slide of a Bible passage, or null.
     */
    PublicLive.BibleSlide bibleSlide() {
        LivePanel lp = mainPanel.getLivePanel();
        if (!(lp.getDisplayable() instanceof org.quelea.data.displayable.BiblePassage passage)) {
            return null;
        }
        org.quelea.data.bible.BibleVerse[] verses = passage.getVerses();
        int index = sectionIndex();
        var sections = lp.getLyricsPanel().getLyricsList().getItems();
        List<Integer> indices = List.of();
        if (index >= 0 && index < sections.size()) {
            if (passage.isParallel()) {
                indices = passage.getParallelSectionVerseIndices(sections.get(index));
            } else {
                List<String> verseTexts = new ArrayList<>();
                for (org.quelea.data.bible.BibleVerse verse : verses) {
                    verseTexts.add(verse == null ? "" : verse.getVerseText());
                }
                List<String> slides = new ArrayList<>();
                for (TextSection section : sections) {
                    slides.add(String.join(" ", section.getText(false, false)));
                }
                indices = BibleSlides.versesPerSlide(slides, verseTexts).get(index);
            }
        }
        List<PublicLive.VerseRef> onSlide = new ArrayList<>();
        int book = 0;
        String translation = null;
        for (int i : indices) {
            org.quelea.data.bible.BibleVerse verse = verses[i];
            if (verse != null) {
                onSlide.add(new PublicLive.VerseRef(verse.getChapterNum(), verse.getNum()));
            }
        }
        for (org.quelea.data.bible.BibleVerse verse : verses) {
            if (verse != null && verse.getChapter() != null && verse.getChapter().getBook() != null) {
                book = verse.getChapter().getBook().getBookNumber();
                if (verse.getChapter().getBook().getBible() != null) {
                    translation = verse.getChapter().getBook().getBible().getBibleName();
                }
                break;
            }
        }
        return new PublicLive.BibleSlide(translation, passage.getLocation(), book, onSlide);
    }

    private static List<String> lines(String[] text) {
        List<String> lines = new ArrayList<>(text.length);
        for (String line : text) {
            if (line != null) {
                lines.add(ItemText.plain(line));
            }
        }
        return lines;
    }

    /**
     * @return the zero-based selected section of the live item, or -1.
     */
    int sectionIndex() {
        LivePanel lp = mainPanel.getLivePanel();
        Displayable d = lp.getDisplayable();
        // The slide previews number their slides from 1, with 0 or -1 for none.
        if (d instanceof PresentationDisplayable) {
            return Math.max(-1, lp.getPresentationPanel().getPresentationPreview().getSelectedIndex() - 1);
        }
        if (d instanceof PdfDisplayable) {
            return Math.max(-1, lp.getPdfPanel().getPresentationPreview().getSelectedIndex() - 1);
        }
        if (d instanceof ImageGroupDisplayable) {
            return Math.max(-1, lp.getImageGroupPanel().getPresentationPreview().getSelectedIndex() - 1);
        }
        if (d instanceof TextDisplayable) {
            return lp.getLyricsPanel().getCurrentIndex();
        }
        return -1;
    }

    /**
     * @return the number of sections or slides in the live item.
     */
    int sectionCount() {
        LivePanel lp = mainPanel.getLivePanel();
        Displayable d = lp.getDisplayable();
        if (d instanceof PresentationDisplayable) {
            return lp.getPresentationPanel().getPresentationPreview().size();
        }
        if (d instanceof PdfDisplayable) {
            return lp.getPdfPanel().getPresentationPreview().size();
        }
        if (d instanceof ImageGroupDisplayable) {
            return lp.getImageGroupPanel().getPresentationPreview().size();
        }
        if (d instanceof TextDisplayable) {
            return lp.getLyricsPanel().getLyricsList().getItems().size();
        }
        return 0;
    }

    /**
     * @return the displayables that item ids must be kept for.
     */
    List<Displayable> displayablesInUse() {
        List<Displayable> inUse = new ArrayList<>();
        for (IndexedDisplayable item : mainPanel.getSchedulePanel().getScheduleList().getItems()) {
            inUse.add(item.displayable());
        }
        inUse.add(mainPanel.getLivePanel().getDisplayable());
        inUse.add(mainPanel.getPreviewPanel().getDisplayable());
        return inUse;
    }

    List<IndexedDisplayable> occurrencesInUse() {
        List<IndexedDisplayable> inUse = new ArrayList<>(mainPanel.getSchedulePanel().getScheduleList().getItems());
        inUse.add(mainPanel.getLivePanel().getScheduleItem());
        inUse.add(mainPanel.getPreviewPanel().getScheduleItem());
        return inUse;
    }
}
