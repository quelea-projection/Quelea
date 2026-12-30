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
package org.quelea.services.importexport;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.quelea.data.displayable.SongDisplayable;
import org.quelea.services.utils.LineTypeChecker;
import org.quelea.services.utils.LoggerUtils;
import org.quelea.services.utils.UnicodeReader;
import org.quelea.windows.main.StatusPanel;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

/**
 * A parser for importing Opensong databases
 * <p>
 * @author Michael
 */
public class OpensongParser implements SongParser {

    private static final Logger LOGGER = LoggerUtils.getLogger();

    @Override
    public List<SongDisplayable> getSongs(File location, StatusPanel statusPanel) throws IOException {
        try (ZipFile file = new ZipFile(location, Charset.forName("Cp437"))) {
            List<SongDisplayable> ret = new ArrayList<>();
            final Enumeration<? extends ZipEntry> entries = file.entries();
            while (entries.hasMoreElements()) {
                String fileName = null;
                try {
                    final ZipEntry entry = entries.nextElement();
                    fileName = entry.getName();
                    DocumentBuilderFactory dbFactory = DocumentBuilderFactory.newInstance();
                    dbFactory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                    dbFactory.setFeature("http://xml.org/sax/features/external-general-entities", false);
                    dbFactory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
                    dbFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                    dbFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
                    DocumentBuilder dBuilder = dbFactory.newDocumentBuilder();
                    Document doc = dBuilder.parse(new InputSource(new UnicodeReader(file.getInputStream(entry), "UTF-8")));
                    NodeList list = doc.getChildNodes();
                    for (int i = 0; i < list.getLength(); i++) {
                        if (list.item(i).getNodeName().equalsIgnoreCase("song")) {
                            SongDisplayable displayable = getDisplayable(list.item(i));
                            if (displayable != null) {
                                ret.add(displayable);
                            }
                        }
                    }
                } catch (IOException | ParserConfigurationException | SAXException ex) {
                    LOGGER.log(Level.WARNING, "Error importing opensong: " + fileName, ex);
                }
            }
            return ret;
        }
    }

    /**
     * Get a song displayable from a song node.
     *
     * @param root the "song" root node
     * @return the SongDisplayable represented by this node.
     */
    private SongDisplayable getDisplayable(Node root) {
        NodeList nl = root.getChildNodes();
        String title = "";
        String author = "";
        String lyrics = "";
        String copyright = "";
        String key = "";
        String ccli = "";
        String capo = "";
        for (int i = 0; i < nl.getLength(); i++) {
            Node node = nl.item(i);
            if (node.getNodeName().equalsIgnoreCase("title")) {
                title = node.getTextContent();
            } else if (node.getNodeName().equalsIgnoreCase("author")) {
                author = node.getTextContent();
            } else if (node.getNodeName().equalsIgnoreCase("copyright")) {
                copyright = node.getTextContent();
            } else if (node.getNodeName().equalsIgnoreCase("key")) {
                key = node.getTextContent();
            } else if (node.getNodeName().equalsIgnoreCase("ccli")) {
                ccli = node.getTextContent();
            } else if (node.getNodeName().equalsIgnoreCase("capo")) {
                capo = node.getTextContent();
            } else if (node.getNodeName().equalsIgnoreCase("lyrics")) {
                lyrics = node.getTextContent();
            }
        }
        if (title.isEmpty()) {
            return null;
        }
        SongDisplayable ret = new SongDisplayable(title, author);
        ret.setLyrics(processLyrics(lyrics));
        ret.setCopyright(copyright);
        ret.setKey(key);
        ret.setCcli(ccli);
        ret.setCapo(capo);
        return ret;
    }

    private String processLyrics(String lyrics) {
        StringBuilder ret = new StringBuilder();
        String[] arr = expandNumberedSections(lyrics).split("\n");
        for (String line : arr) {
            line = line.trim();
            if (line.startsWith(";") || line.equals(".") || (line.isEmpty() && ret.isEmpty())) {
                continue; // A comment, a chord line without chords or a blank line before the song starts
            }
            if (line.startsWith("[") && line.endsWith("]") && line.length() > 2) {
                int length = ret.length();
                if (length > 0 && (length < 2 || ret.charAt(length - 2) != '\n')) {
                    ret.append('\n');
                }
                line = getSectionTitle(line.substring(1, line.length() - 1));
            } else if (line.startsWith(".")) {
                line = getChordLine(line.substring(1));
            } else if (line.endsWith("||")) {
                line = line.substring(0, line.length() - 2) + "\n";
            } else if (line.equals("---")) {
                line = "";
            }
            line = line.replace("|", "\n");
            ret.append(line).append("\n");
        }
        return ret.toString();
    }

    /** Get the section title for an OpenSong heading, which can be in either case, such as V1 or c. */
    private String getSectionTitle(String heading) {
        if (new LineTypeChecker(heading).getLineType() == LineTypeChecker.Type.TITLE) {
            return heading; // Already a full name, such as Chorus or Bridge 2
        }
        String name = switch (Character.toUpperCase(heading.charAt(0))) {
            case 'V' -> "Verse";
            case 'C' -> "Chorus";
            case 'T' -> "Tag";
            case 'B' -> "Bridge";
            case 'P' -> "Pre-Chorus";
            default -> "";
        };
        if (name.isEmpty()) {
            return "Verse";
        }
        return heading.length() > 1 ? name + " " + heading.substring(1) : name;
    }

    /** Mark chords that Quelea wouldn't recognise, such as fis or N.C., so they aren't shown as lyrics. */
    private String getChordLine(String line) {
        line = line.replace('|', ' ');
        if (new LineTypeChecker(line).getLineType() == LineTypeChecker.Type.NORMAL) {
            return line + "//chords";
        }
        return line;
    }

    /** Expand OpenSong's interleaved numbered lines before parsing sections. */
    private String expandNumberedSections(String lyrics) {
        StringBuilder expanded = new StringBuilder();
        List<String> lines = new ArrayList<>();
        String heading = "";
        for (String rawLine : lyrics.split("\n", -1)) {
            String line = rawLine.trim();
            if (line.startsWith("[") && line.endsWith("]") && line.length() > 2) {
                appendNumberedSection(expanded, heading, lines);
                heading = line;
                lines.clear();
            } else {
                lines.add(rawLine);
            }
        }
        appendNumberedSection(expanded, heading, lines);
        return expanded.toString();
    }

    private void appendNumberedSection(StringBuilder result, String heading, List<String> lines) {
        Set<Character> numbers = new LinkedHashSet<>();
        for (String line : lines) {
            if (isNumberedLine(line) && !line.substring(1).trim().isEmpty()) {
                numbers.add(line.charAt(0));
            }
        }
        if (numbers.isEmpty()) {
            if (!heading.isEmpty()) {
                result.append(heading).append('\n');
            }
            for (String line : lines) {
                result.append(line).append('\n');
            }
            return;
        }

        String section = heading.isEmpty() ? "V" : heading.substring(1, heading.length() - 1).replaceFirst("[0-9]+$", "");
        if (section.isEmpty()) {
            section = "V";
        }
        section = section.toUpperCase(Locale.ROOT);
        for (char number : numbers) {
            result.append('[').append(section).append(number).append("]\n");
            for (String line : lines) {
                if (isNumberedLine(line)) {
                    if (line.charAt(0) == number && !line.substring(1).trim().isEmpty()) {
                        result.append(line.substring(1)).append('\n');
                    }
                } else if (!line.trim().isEmpty()) {
                    // Chords and unnumbered lines are shared by the numbered verses.
                    result.append(line).append('\n');
                }
            }
        }
    }

    private boolean isNumberedLine(String line) {
        return !line.isEmpty() && line.charAt(0) >= '1' && line.charAt(0) <= '9';
    }

}
