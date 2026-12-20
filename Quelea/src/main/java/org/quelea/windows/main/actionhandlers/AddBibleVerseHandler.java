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
package org.quelea.windows.main.actionhandlers;

import java.util.ArrayList;
import java.util.List;
import org.quelea.data.ThemeDTO;
import org.quelea.data.bible.Bible;
import org.quelea.data.bible.BibleBook;
import org.quelea.data.bible.BibleChapter;
import org.quelea.data.bible.BibleVerse;
import org.quelea.data.displayable.BiblePassage;
import org.quelea.data.displayable.Displayable;
import org.quelea.data.displayable.IndexedDisplayable;
import org.quelea.windows.main.QueleaApp;
import org.quelea.windows.main.schedule.ScheduleList;

/**
 *
 * @author Arvid
 */
public class AddBibleVerseHandler {

    public void add() {
        ScheduleList sl = QueleaApp.get().getMainWindow().getMainPanel().getSchedulePanel().getScheduleList();
        var live = QueleaApp.get().getMainWindow().getMainPanel().getLivePanel();
        Displayable d = live.getDisplayable();
        if (d instanceof BiblePassage passage) {
            add(sl, passage, live.getScheduleItem());
        }
    }

    void add(ScheduleList sl, BiblePassage passage) {
        add(sl, passage, null);
    }

    void add(ScheduleList sl, BiblePassage passage, IndexedDisplayable occurrence) {
        if (passage.getVerses().length == 0) {
            return;
        }
        Bible b = passage.getVerses()[0].getChapter().getBook().getBible();
        if (b == null) {
            return;
        }
        ThemeDTO theme = passage.getTheme();
        List<BibleVerse> newVerses = new ArrayList<>();
        int lastNumber = 0;
        int chapter = 0;
        int i = 0;
        for (BibleVerse bv : passage.getVerses()) {
            int verseNum = bv.getNum();
            int chapterNum = bv.getChapter().getNum();
            int bookNum = bv.getChapter().getBook().getBookNumber();
            BibleBook book = b.getBookByNumber(bookNum);
            newVerses.add(book.getChapter(chapterNum - 1).getVerse(verseNum));
            if (i == passage.getVerses().length - 1) {
                newVerses.add(book.getChapter(chapterNum - 1).getVerse(verseNum + 1));
            }
            if (newVerses.get(newVerses.size() - 1) != null) {
                lastNumber = verseNum + 1;
            } else if (newVerses.get(newVerses.size() - 1) == null) {
                newVerses.remove(newVerses.size() - 1);
                BibleChapter nextChapter = book.getChapter(chapterNum);
                if (nextChapter == null) { //Already at the end of the book
                    return;
                }
                newVerses.add(nextChapter.getVerse(1));
                chapter = bv.getChapter().getNum() + 1;
                lastNumber = 1;
            }
            i++;
        }
        BibleVerse firstVerse = newVerses.getFirst();
        String passageNumber = passage.getLocation().split(" (?=\\d)")[1];
        if (chapter > 0) {
            passageNumber = passageNumber + ";" + chapter + ":" + lastNumber;
        } else if (passageNumber.contains(";") || (passageNumber.contains(","))) {
            if (passageNumber.contains(";")) {
                if (passageNumber.substring(passageNumber.lastIndexOf(";")).contains("-")) {
                    passageNumber = passageNumber.substring(0, passageNumber.lastIndexOf("-") + 1) + lastNumber;
                } else
                    passageNumber = passageNumber + "-" + lastNumber;
            } else {
                if (passageNumber.substring(passageNumber.lastIndexOf(",")).contains("-")) {
                    passageNumber = passageNumber.substring(0, passageNumber.lastIndexOf("-") + 1) + lastNumber;
                } else
                    passageNumber = passageNumber + "-" + lastNumber;
            }
        } else {
            if (passageNumber.contains("-")) {
                passageNumber = passageNumber.substring(0, passageNumber.indexOf("-") + 1) + lastNumber;
            } else if (passageNumber.contains(":")) {
                passageNumber = passageNumber + "-" + lastNumber;
            }
        }
        String summary = firstVerse.getChapter().getBook() + " " + passageNumber + "\n" + b.getBibleName();
        BiblePassage replacement = new BiblePassage(summary, newVerses.toArray(new BibleVerse[0]), theme, passage.getMulti());
        if (passage.isParallel()) {
            replacement = replacement.withVersions(passage.getBibleVersions(), passage.getChosenReferences());
            if (replacement == null) {
                return;
            }
        }
        int index = occurrence == null ? sl.indexOfDisplayableIdentity(passage) : sl.indexOfOccurrence(occurrence);
        IndexedDisplayable original = index < 0 ? null : sl.getItems().get(index);
        sl.getSelectionModel().clearSelection();
        index = sl.replaceItem(original, replacement);
        if (index != -1) {
            sl.getSelectionModel().clearAndSelect(index);
        }
    }
}
