package soundgram.music.lyrics;

import org.json.JSONArray;
import org.json.JSONObject;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded LRC/enhanced LRC, lrc.red media-time TTML and canonical Lyricsfile 1.0 parsing. */
public final class LyricsParser {
    public static final int MAX_CHARS = 262144;
    private static final Pattern STAMP = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern WORD = Pattern.compile("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>");
    private LyricsParser() {}
    private static void bounded(String text) {
        if (text == null || text.length() > MAX_CHARS) throw new IllegalArgumentException("Invalid lyrics size");
    }
    private static long stamp(Matcher match) {
        int seconds = Integer.parseInt(match.group(2));
        if (seconds >= 60) return -1;
        String fraction = match.group(3);
        return Long.parseLong(match.group(1)) * 60000 + seconds * 1000L
                + (fraction == null ? 0 : Long.parseLong((fraction + "000").substring(0, 3)));
    }
    public static LyricsDocument lrc(String text) {
        bounded(text);
        ArrayList<LyricsDocument.Line> lines = new ArrayList<>();
        Matcher offsetTag = Pattern.compile("(?im)^\\[offset:([+-]?\\d{1,6})\\]$").matcher(text.trim());
        long offset = offsetTag.find() ? Long.parseLong(offsetTag.group(1)) : 0;
        for (String row : text.split("\\r?\\n")) {
            Matcher times = STAMP.matcher(row); ArrayList<Long> starts = new ArrayList<>(); int end = 0;
            while (times.find() && times.start() == end) { long time = stamp(times); if (time >= 0) starts.add(time); end = times.end(); }
            if (starts.isEmpty()) continue;
            String content = row.substring(end); ArrayList<LyricsDocument.Word> words = new ArrayList<>();
            Matcher tags = WORD.matcher(content); int previousEnd = -1; long previousTime = -1;
            while (tags.find()) {
                if (previousEnd >= 0) words.add(new LyricsDocument.Word(content.substring(previousEnd,tags.start()), previousTime + offset, stamp(tags) + offset));
                previousTime = stamp(tags); previousEnd = tags.end();
            }
            if (previousEnd >= 0) words.add(new LyricsDocument.Word(content.substring(previousEnd), previousTime + offset, -1));
            String plain = WORD.matcher(content).replaceAll("");
            for (long start : starts) lines.add(line(plain, Math.max(0,start + offset), -1, starts.size() == 1 ? words : Collections.emptyList()));
            if (lines.size() > LyricsDocument.MAX_LINES) throw new IllegalArgumentException("Too many lines");
        }
        lines.sort(Comparator.comparingLong(line -> line.start));
        return new LyricsDocument(lines,false);
    }
    public static LyricsDocument plain(String text) {
        bounded(text); ArrayList<LyricsDocument.Line> lines = new ArrayList<>();
        for (String row : text.split("\\r?\\n")) if (!row.trim().isEmpty()) lines.add(line(row,-1,-1,Collections.emptyList()));
        return new LyricsDocument(lines,false);
    }
    private static LyricsDocument.Line line(String text,long start,long end,List<LyricsDocument.Word> words) {
        if (start>=0 && end>=0 && end<start) throw new IllegalArgumentException("Invalid line interval");
        if (text.length()>8192 || start > LyricsDocument.MAX_TIME || end > LyricsDocument.MAX_TIME) throw new IllegalArgumentException("Invalid lyrics line");
        if (start < 0) return new LyricsDocument.Line(text,-1,-1,Collections.emptyList());
        StringBuilder joined = new StringBuilder();for (LyricsDocument.Word word : words) joined.append(word.text);
        if (!joined.toString().equals(text)) return new LyricsDocument.Line(text,start,end,Collections.emptyList());
        long previous = start;
        for (LyricsDocument.Word word : words) {
            if (word.start < previous || word.start < 0 || word.start > LyricsDocument.MAX_TIME
                    || word.end > LyricsDocument.MAX_TIME || word.end >= 0 && word.end < word.start
                    || end >= 0 && word.end > end) return new LyricsDocument.Line(text,start,end,Collections.emptyList());
            previous = word.start;
        }
        return new LyricsDocument.Line(text,start,end,words);
    }
    private static long mediaTime(String raw) {
        try {
            if (raw.matches("\\d+(\\.\\d+)?ms")) return Math.round(Double.parseDouble(raw.substring(0,raw.length()-2)));
            if (raw.matches("\\d+(\\.\\d+)?s?")) return Math.round(Double.parseDouble(raw.replace("s",""))*1000);
            if (raw.matches("\\d{1,2}:\\d{2}:\\d{2}(\\.\\d+)?")) {
                String[] p=raw.split(":"); if(Integer.parseInt(p[1])>=60 || Double.parseDouble(p[2])>=60)return -1;
                return Math.round((Integer.parseInt(p[0])*3600+Integer.parseInt(p[1])*60+Double.parseDouble(p[2]))*1000);
            }
        } catch(NumberFormatException ignored) { return -1; }
        return -1;
    }
    public static LyricsDocument ttml(String text) throws Exception {
        bounded(text);
        if (text.contains("<!DOCTYPE") || text.contains("<!ENTITY")) throw new IllegalArgumentException("XML declarations forbidden");
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);
        factory.setExpandEntityReferences(false);
        var builder=factory.newDocumentBuilder();builder.setEntityResolver((publicId,systemId)->new InputSource(new StringReader("")));
        Element root=builder.parse(new InputSource(new StringReader(text))).getDocumentElement();
        if (!"tt".equals(root.getLocalName()) || !"http://www.w3.org/ns/ttml".equals(root.getNamespaceURI())) throw new IllegalArgumentException("Not TTML");
        String timeBase=root.getAttributeNS("http://www.w3.org/ns/ttml#parameter","timeBase");
        if(!timeBase.isEmpty() && !timeBase.equals("media"))throw new IllegalArgumentException("Unsupported TTML time base");
        ArrayList<LyricsDocument.Line> lines=new ArrayList<>();
        NodeList paragraphs=root.getElementsByTagNameNS("*","p");
        if(paragraphs.getLength()>LyricsDocument.MAX_LINES)throw new IllegalArgumentException("Too many TTML lines");
        for(int i=0;i<paragraphs.getLength();i++) {
            Element p=(Element)paragraphs.item(i);
            long start=mediaTime(p.getAttribute("begin")),end=mediaTime(p.getAttribute("end"));
            for(Node ancestor=p.getParentNode();ancestor instanceof Element;ancestor=ancestor.getParentNode()) {
                Element parent=(Element)ancestor;
                if(parent.hasAttribute("begin") || "seq".equals(parent.getAttribute("timeContainer")))start=end=-1;
            }
            StringBuilder content=new StringBuilder();ArrayList<LyricsDocument.Word> words=new ArrayList<>();
            for(Node child=p.getFirstChild();child!=null;child=child.getNextSibling()) {
                if(child instanceof Element) {
                    Element span=(Element)child;
                    // Translations, romanizations and background vocals are not merged into main words.
                    String role=span.getAttributeNS("http://www.w3.org/ns/ttml#metadata","role");
                    if(!role.isEmpty())continue;
                    String value=span.getTextContent();content.append(value);
                    long begin=mediaTime(span.getAttribute("begin")),finish=mediaTime(span.getAttribute("end"));
                    if(begin>=0 && finish>=begin)words.add(new LyricsDocument.Word(value,begin,finish));
                } else if(child.getNodeType()==Node.TEXT_NODE) content.append(child.getNodeValue());
            }
            String plain=content.toString();StringBuilder wordText=new StringBuilder();for(var word:words)wordText.append(word.text);
            if("seq".equals(p.getAttribute("timeContainer")) || !plain.trim().equals(wordText.toString().trim()))words.clear();
            else if(!words.isEmpty())plain=wordText.toString();
            lines.add(line(plain,start,end>=start?end:-1,words));
        }
        lines.sort(Comparator.comparingLong(line->line.start));
        return new LyricsDocument(lines,false);
    }

    private static final class Segment {
        String text="";long start=-1,end=-1;final ArrayList<LyricsDocument.Word> words=new ArrayList<>();
        void field(String key,String value) throws Exception {
            if(key.equals("text")) text=scalar(value);
            else if(key.equals("start_ms"))start=Long.parseLong(value);
            else if(key.equals("end_ms"))end=Long.parseLong(value);
        }
    }
    private static String scalar(String value) throws Exception {
        if(value.startsWith("\""))return new JSONArray("["+value+"]").getString(0);
        if(value.startsWith("'")) {
            if(value.length()<2 || !value.endsWith("'"))throw new IllegalArgumentException("Invalid YAML string");
            return value.substring(1,value.length()-1).replace("''","'");
        }
        if(value.contains(" #") || value.contains(": "))throw new IllegalArgumentException("Unsupported YAML scalar");
        if(value.matches("[!&*|>{\\[].*"))throw new IllegalArgumentException("Unsupported YAML scalar");
        return value;
    }
    /** Canonical block mapping/sequence only; unsupported YAML falls back to provider LRC/plain. */
    public static LyricsDocument lyricsfile(String text) throws Exception {
        bounded(text);boolean version=false,inLines=false;int lineIndent=-1,wordIndent=-1;
        Segment line=null,word=null;ArrayList<LyricsDocument.Line> lines=new ArrayList<>();
        for(String raw:text.split("\\r?\\n")) {
            if(raw.indexOf('\t')>=0)throw new IllegalArgumentException("Unsupported YAML indentation");
            String row=raw.trim();if(row.isEmpty() || row.startsWith("#"))continue;
            int indent=0;while(indent<raw.length() && raw.charAt(indent)==' ')indent++;
            if(indent==0 && !(inLines && row.startsWith("- "))) {
                if(row.startsWith("version:"))version=scalar(row.substring(8).trim()).equals("1.0");
                if(row.equals("lines:")){inLines=true;continue;}
                if(inLines)break;
                continue;
            }
            if(!inLines)continue;
            boolean item=row.startsWith("- ");
            if(item && (lineIndent<0 || indent==lineIndent)) {
                if(line!=null){if(word!=null)line.words.add(new LyricsDocument.Word(word.text,word.start,word.end));lines.add(finish(line));}
                line=new Segment();word=null;lineIndent=indent;wordIndent=-1;
            } else if(item && wordIndent>=0 && indent==wordIndent) {
                if(word!=null)line.words.add(new LyricsDocument.Word(word.text,word.start,word.end));word=new Segment();
            }
            if(line==null)throw new IllegalArgumentException("Invalid lyricsfile lines");
            if(row.equals("words:")){wordIndent=indent+2;continue;}
            String field=item?row.substring(2):row;int colon=field.indexOf(':');
            if(colon<0)throw new IllegalArgumentException("Unsupported YAML line");
            (wordIndent>=0 && indent>=wordIndent ? word : line).field(field.substring(0,colon),field.substring(colon+1).trim());
        }
        if(line!=null){if(word!=null)line.words.add(new LyricsDocument.Word(word.text,word.start,word.end));lines.add(finish(line));}
        if(!version)throw new IllegalArgumentException("Unsupported Lyricsfile version");
        lines.sort(Comparator.comparingLong(lineValue->lineValue.start));return new LyricsDocument(lines,false);
    }
    private static LyricsDocument.Line finish(Segment line) {
        StringBuilder joined=new StringBuilder();for(var word:line.words)joined.append(word.text);
        if(line.text.isEmpty())line.text=joined.toString();
        if(!line.text.equals(joined.toString()))line.words.clear();
        return line(line.text,line.start,line.end,line.words);
    }
}
