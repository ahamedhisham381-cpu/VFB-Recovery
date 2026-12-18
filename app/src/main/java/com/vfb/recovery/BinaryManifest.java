package com.vfb.recovery;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class BinaryManifest {
    private static final int XML_TYPE = 0x0003;
    private static final int STRING_POOL_TYPE = 0x0001;
    private static final int RESOURCE_MAP_TYPE = 0x0180;
    private static final int START_ELEMENT_TYPE = 0x0102;
    private static final int END_ELEMENT_TYPE = 0x0103;
    private static final int VALUE_STRING = 0x03;
    private static final int VALUE_DECIMAL = 0x10;
    private static final int VALUE_HEX = 0x11;
    private static final int VALUE_BOOLEAN = 0x12;
    private static final int MAX_STRINGS = 200_000;

    static final class Element {
        final String name;
        final Element parent;
        final List<Element> children = new ArrayList<>();
        final List<Attribute> attributes = new ArrayList<>();

        Element(String name, Element parent) {
            this.name = name;
            this.parent = parent;
        }

        String get(String name) {
            for (Attribute attribute : attributes) {
                if (attribute.name.equals(name)) return attribute.value;
            }
            return null;
        }

        List<Element> findAll(String tag) {
            List<Element> found = new ArrayList<>();
            collect(tag, found);
            return found;
        }

        private void collect(String tag, List<Element> found) {
            if (name.equals(tag)) found.add(this);
            for (Element child : children) child.collect(tag, found);
        }
    }

    private static final class Attribute {
        final String name;
        final String value;

        Attribute(String name, String value) {
            this.name = name;
            this.value = value;
        }
    }

    static Element parse(byte[] bytes) throws ParseException {
        if (bytes == null || bytes.length < 8) throw new ParseException("Manifest is too short.");
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int type = u16(data, 0);
        int rootHeaderSize = u16(data, 2);
        long rootSize = u32(data, 4);
        if (type != XML_TYPE) throw new ParseException("Manifest is not Android binary XML.");
        if (rootHeaderSize < 8 || rootSize > bytes.length || rootSize < rootHeaderSize) {
            throw new ParseException("Invalid Android binary XML header.");
        }

        List<String> strings = Collections.emptyList();
        List<Element> stack = new ArrayList<>();
        Element root = null;
        int pos = rootHeaderSize;
        int limit = (int) rootSize;

        while (pos + 8 <= limit) {
            int chunkType = u16(data, pos);
            int headerSize = u16(data, pos + 2);
            long chunkSizeLong = u32(data, pos + 4);
            if (headerSize < 8 || chunkSizeLong < headerSize
                    || chunkSizeLong > limit - pos) {
                throw new ParseException("Malformed Android binary XML chunk.");
            }
            int chunkSize = (int) chunkSizeLong;

            if (chunkType == STRING_POOL_TYPE) {
                strings = readStringPool(data, pos, headerSize, chunkSize);
            } else if (chunkType == START_ELEMENT_TYPE) {
                Element element = readElement(data, pos, headerSize, chunkSize, strings,
                        stack.isEmpty() ? null : stack.get(stack.size() - 1));
                if (stack.isEmpty()) {
                    if (root != null) throw new ParseException("Multiple manifest roots found.");
                    root = element;
                } else {
                    stack.get(stack.size() - 1).children.add(element);
                }
                stack.add(element);
            } else if (chunkType == END_ELEMENT_TYPE) {
                if (stack.isEmpty()) throw new ParseException("Unbalanced manifest element.");
                int extension = pos + headerSize;
                requireRange(data, extension, 8, pos + chunkSize);
                String closingName = stringAt(strings, (int) u32(data, extension + 4));
                Element open = stack.remove(stack.size() - 1);
                if (!open.name.equals(closingName)) {
                    throw new ParseException("Mismatched Android manifest element.");
                }
            }
            pos += chunkSize;
        }

        if (root == null || !root.name.equals("manifest")) {
            throw new ParseException("No <manifest> root element was found.");
        }
        if (!stack.isEmpty()) throw new ParseException("Manifest contains unclosed elements.");
        return root;
    }

    private static Element readElement(
            ByteBuffer data, int pos, int headerSize, int chunkSize, List<String> strings,
            Element parent
    ) throws ParseException {
        int extension = pos + headerSize;
        requireRange(data, extension, 20, pos + chunkSize);
        int nameIndex = (int) u32(data, extension + 4);
        int attributeStart = u16(data, extension + 8);
        int attributeSize = u16(data, extension + 10);
        int attributeCount = u16(data, extension + 12);
        if (attributeSize < 20) throw new ParseException("Invalid manifest attribute size.");
        int attributes = extension + attributeStart;
        long attributesEnd = (long) attributes + (long) attributeSize * attributeCount;
        if (attributes < extension || attributesEnd > (long) pos + chunkSize) {
            throw new ParseException("Manifest attributes exceed their chunk.");
        }

        Element element = new Element(stringAt(strings, nameIndex), parent);
        for (int i = 0; i < attributeCount; i++) {
            int attr = attributes + i * attributeSize;
            int attrNameIndex = (int) u32(data, attr + 4);
            int rawValueIndex = (int) u32(data, attr + 8);
            int valueType = u8(data, attr + 15);
            long valueData = u32(data, attr + 16);
            String value = rawValueIndex >= 0
                    ? stringAt(strings, rawValueIndex)
                    : decodeValue(valueType, valueData, strings);
            element.attributes.add(new Attribute(stringAt(strings, attrNameIndex), value));
        }
        return element;
    }

    private static List<String> readStringPool(
            ByteBuffer data, int pos, int headerSize, int chunkSize
    ) throws ParseException {
        if (headerSize < 28) throw new ParseException("Invalid manifest string pool.");
        int count = (int) u32(data, pos + 8);
        int flags = (int) u32(data, pos + 16);
        int stringsStart = (int) u32(data, pos + 20);
        if (count < 0 || count > MAX_STRINGS || (long) headerSize + (long) count * 4 > chunkSize) {
            throw new ParseException("Manifest string pool has invalid bounds.");
        }
        long dataStartLong = (long) pos + stringsStart;
        if (stringsStart < headerSize || dataStartLong > (long) pos + chunkSize) {
            throw new ParseException("Manifest string data is out of bounds.");
        }
        int dataStart = (int) dataStartLong;
        int chunkEnd = pos + chunkSize;
        boolean utf8 = (flags & 0x100) != 0;
        List<String> strings = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            long offset = u32(data, pos + headerSize + i * 4);
            long stringPosLong = (long) dataStart + offset;
            if (stringPosLong < dataStart || stringPosLong >= chunkEnd) {
                throw new ParseException("Manifest string offset is out of bounds.");
            }
            int stringPos = (int) stringPosLong;
            strings.add(utf8
                    ? readUtf8String(data, stringPos, chunkEnd)
                    : readUtf16String(data, stringPos, chunkEnd));
        }
        return strings;
    }

    private static String readUtf8String(ByteBuffer data, int pos, int end) throws ParseException {
        Length chars = readLength8(data, pos, end);
        Length bytes = readLength8(data, pos + chars.bytes, end);
        int start = pos + chars.bytes + bytes.bytes;
        requireRange(data, start, bytes.value, end);
        byte[] value = new byte[bytes.value];
        ByteBuffer copy = data.duplicate();
        copy.position(start);
        copy.get(value);
        return new String(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String readUtf16String(ByteBuffer data, int pos, int end) throws ParseException {
        Length chars = readLength16(data, pos, end);
        long byteLength = (long) chars.value * 2;
        if (byteLength > Integer.MAX_VALUE) throw new ParseException("Manifest string is too long.");
        int start = pos + chars.bytes;
        requireRange(data, start, (int) byteLength, end);
        ByteBuffer copy = data.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        copy.position(start);
        copy.limit(start + (int) byteLength);
        return java.nio.charset.StandardCharsets.UTF_16LE.decode(copy).toString();
    }

    private static final class Length {
        final int value;
        final int bytes;

        Length(int value, int bytes) {
            this.value = value;
            this.bytes = bytes;
        }
    }

    private static Length readLength8(ByteBuffer data, int pos, int end) throws ParseException {
        requireRange(data, pos, 1, end);
        int first = u8(data, pos);
        if ((first & 0x80) == 0) return new Length(first, 1);
        requireRange(data, pos, 2, end);
        return new Length(((first & 0x7f) << 8) | u8(data, pos + 1), 2);
    }

    private static Length readLength16(ByteBuffer data, int pos, int end) throws ParseException {
        requireRange(data, pos, 2, end);
        int first = u16(data, pos);
        if ((first & 0x8000) == 0) return new Length(first, 2);
        requireRange(data, pos, 4, end);
        return new Length(((first & 0x7fff) << 16) | u16(data, pos + 2), 4);
    }

    private static String decodeValue(int type, long value, List<String> strings)
            throws ParseException {
        if (type == VALUE_STRING) return stringAt(strings, (int) value);
        if (type == VALUE_BOOLEAN) return value != 0 ? "true" : "false";
        if (type == VALUE_DECIMAL) return Long.toString(value);
        if (type == VALUE_HEX) return "0x" + Long.toHexString(value);
        return Long.toString(value);
    }

    private static String stringAt(List<String> strings, int index) throws ParseException {
        if (index < 0 || index >= strings.size()) {
            throw new ParseException("Manifest contains an invalid string reference.");
        }
        return strings.get(index);
    }

    private static int u8(ByteBuffer data, int pos) throws ParseException {
        requireRange(data, pos, 1, data.limit());
        return data.get(pos) & 0xff;
    }

    private static int u16(ByteBuffer data, int pos) throws ParseException {
        requireRange(data, pos, 2, data.limit());
        return data.getShort(pos) & 0xffff;
    }

    private static long u32(ByteBuffer data, int pos) throws ParseException {
        requireRange(data, pos, 4, data.limit());
        return data.getInt(pos) & 0xffffffffL;
    }

    private static void requireRange(ByteBuffer data, int pos, int length, int end)
            throws ParseException {
        if (pos < 0 || length < 0 || (long) pos + length > end || end > data.limit()) {
            throw new ParseException("Truncated or malformed Android binary XML.");
        }
    }

    static final class ParseException extends Exception {
        private static final long serialVersionUID = 1L;

        ParseException(String message) {
            super(message);
        }
    }
}
