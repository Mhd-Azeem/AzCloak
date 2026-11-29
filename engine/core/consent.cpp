#include "consent.hpp"

#include "pixel_consent.hpp"
#include <algorithm>
#include <array>
#include <stdexcept>
#include <string_view>

namespace az::consent {
namespace {
using View = std::span<const std::uint8_t>;
constexpr std::array<std::uint8_t, 8> png{137, 80, 78, 71, 13, 10, 26, 10};
constexpr std::string_view pngKey("XML:com.adobe.xmp\0\0\0\0\0", 22);
constexpr std::string_view jpegKey("http://ns.adobe.com/xap/1.0/\0", 29);
constexpr std::string_view marker = "<az:ConsentRecord>";
constexpr std::string_view ns = "https://aztechnova.pages.dev/ns/consent/1.0/";
constexpr std::string_view universalDeclaration = R"(IMAGE USAGE AND EDITING RESTRICTION

The issuer of this photograph declares that permission has not been granted for any AI-based editing, modification, transformation, manipulation, reconstruction or derivative image generation.

This restriction applies to the entire photograph and all its contents.

Explicit authorization from the rights holder is required before performing any modification.

Viewing and non-modifying image analysis are permitted.

Editing consent status: NOT GRANTED.

Restriction scope: ALL IMAGE MODIFICATIONS.

Protocol: AZ AI Consent Protocol.)";
constexpr std::string_view universalPolicy = R"({"protocol":"AZ-AI-Consent","version":"1.0","editing_consent":"not_granted","restriction_scope":"all_image_modifications","ai_editing":"prohibited","ai_training":"prohibited","image_transformation":"prohibited","derivative_generation":"prohibited","viewing":"permitted","non_modifying_analysis":"permitted","explicit_authorization_required":true})";
bool maskValid(unsigned mask) { return (mask >= 1 && mask <= 31) || mask == 63; }

constexpr std::size_t packetLimit = 8192;

bool starts(View data, std::string_view prefix) {
    return data.size() >= prefix.size() && std::equal(prefix.begin(), prefix.end(), data.begin());
}
bool owned(View xml) {
    if (xml.size() > packetLimit) return false;
    const std::string_view text(reinterpret_cast<const char*>(xml.data()), xml.size());
    return text.find(ns) != text.npos && text.find(marker) != text.npos;
}
std::uint32_t crc(View bytes) {
    std::uint32_t result = 0xffffffff;
    for (auto byte : bytes) {
        result ^= byte;
        for (int i = 0; i < 8; ++i) result = (result >> 1) ^ (0xedb88320u & (0u - (result & 1)));
    }
    return ~result;
}
std::uint32_t be32(View b) {
    return (std::uint32_t(b[0]) << 24) | (std::uint32_t(b[1]) << 16) |
           (std::uint32_t(b[2]) << 8) | b[3];
}
void put32(Bytes& b, std::uint32_t value) {
    for (int shift : {24, 16, 8, 0}) b.push_back(static_cast<std::uint8_t>(value >> shift));
}
void append(Bytes& out, View in) { out.insert(out.end(), in.begin(), in.end()); }
void append(Bytes& out, std::string_view in) { out.insert(out.end(), in.begin(), in.end()); }

struct Scan {
    std::size_t start = 0, end = 0, insert = 0;
    View packet{};
    bool unrelated = false;
    bool isPng = false;
};
void track(Scan& result, View packet, std::size_t start, std::size_t end) {
    if (!owned(packet)) { result.unrelated = true; return; }
    if (result.start) throw std::invalid_argument("Multiple AZ consent packets");
    result.start = start;
    result.end = end;
    result.packet = packet;
}
Scan scan(View file) {
    Scan result;
    if (file.size() >= png.size() && std::equal(png.begin(), png.end(), file.begin())) {
        result.isPng = true;
        bool ihdr = false, idat = false;
        for (std::size_t pos = png.size(); pos + 12 <= file.size();) {
            const auto size = be32(file.subspan(pos, 4));
            if (size > file.size() - pos - 12) throw std::invalid_argument("Truncated PNG chunk");
            const auto type = file.subspan(pos + 4, 4);
            const auto payload = file.subspan(pos + 8, size);
            const auto end = pos + 12 + size;
            if (!ihdr && (!starts(type, "IHDR") || size != 13))
                throw std::invalid_argument("PNG header is missing");
            ihdr = true;
            if (starts(type, "IDAT") && !idat) {
                result.insert = pos;
                idat = true;
            }
            if (starts(type, "iTXt") && starts(payload, pngKey.substr(0, 18))) {
                if (be32(file.subspan(end - 4, 4)) != crc(file.subspan(pos + 4, size + 4)))
                    throw std::invalid_argument("XMP chunk checksum failed");
                if (starts(payload, pngKey)) track(result, payload.subspan(pngKey.size()), pos, end);
                else result.unrelated = true;
            }
            if (starts(type, "IEND")) {
                if (!idat || size || end != file.size()) throw std::invalid_argument("Invalid PNG ending");
                return result;
            }
            pos = end;
        }
        throw std::invalid_argument("PNG ending is missing");
    }
    if (file.size() < 4 || file[0] != 0xff || file[1] != 0xd8)
        throw std::invalid_argument("Metadata embedding supports PNG, JPEG and WebP");
    result.insert = 2;
    for (std::size_t pos = 2; pos + 4 <= file.size();) {
        if (file[pos] != 0xff) throw std::invalid_argument("Invalid JPEG segment");
        std::size_t index = pos + 1;
        while (index < file.size() && file[index] == 0xff) ++index;
        if (index + 2 >= file.size()) break;
        const auto type = file[index];
        const std::size_t size = (file[index + 1] << 8) | file[index + 2];
        if (size < 2 || size > file.size() - index - 1)
            throw std::invalid_argument("Truncated JPEG segment");
        const auto end = index + 1 + size;
        if (type == 0xda) {
            if (file[file.size()-2] != 0xff || file.back() != 0xd9)
                throw std::invalid_argument("JPEG ending is missing");
            return result;
        }
        const auto payload = file.subspan(index + 3, size - 2);
        if (type == 0xe1 && starts(payload, jpegKey))
            track(result, payload.subspan(jpegKey.size()), pos, end);
        if (type == 0xe0 && result.insert == pos) result.insert = end;
        pos = end;
    }
    throw std::invalid_argument("JPEG scan is missing");
}

Bytes metadata(int operation, View file, View xml) {
    const auto parsed = scan(file);
    if (operation == 1) return Bytes(parsed.packet.begin(), parsed.packet.end());
    Bytes out;
    const auto position = parsed.start ? parsed.start : parsed.insert;
    const auto end = parsed.start ? parsed.end : position;
    if (operation == 2 && (parsed.unrelated || xml.empty() || !owned(xml)))
        throw std::invalid_argument("Invalid consent packet or existing unrelated XMP");
    if (operation == 2 && parsed.isPng && parsed.start > parsed.insert) {
        // Relocate legacy packets that followed the image payload.
        const auto clean = metadata(0, file, {});
        return metadata(2, clean, xml);
    }
    out.reserve(file.size() + xml.size() + 64);
    append(out, file.first(position));
    if (operation == 2 && parsed.isPng) {
        put32(out, static_cast<std::uint32_t>(xml.size() + pngKey.size()));
        const auto start = out.size();
        append(out, "iTXt");
        append(out, pngKey);
        append(out, xml);
        put32(out, crc(View(out).subspan(start)));
    } else if (operation == 2) {
        const auto size = 2 + jpegKey.size() + xml.size();
        out.insert(out.end(), {0xff, 0xe1, static_cast<std::uint8_t>(size >> 8), static_cast<std::uint8_t>(size)});
        append(out, jpegKey);
        append(out, xml);
    }
    append(out, file.subspan(end));
    return out;
}

std::uint32_t le32(View b) {
    return b[0] | (std::uint32_t(b[1]) << 8) | (std::uint32_t(b[2]) << 16) | (std::uint32_t(b[3]) << 24);
}
void putLittle(Bytes& out, std::uint32_t value, int count) {
    for (int i = 0; i < count; ++i) out.push_back(static_cast<std::uint8_t>(value >> (8 * i)));
}
Bytes webp(int operation, View file, View xml) {
    if (file.size() < 20 || le32(file.subspan(4, 4)) != file.size() - 8)
        throw std::invalid_argument("Invalid WebP size");
    Scan parsed;
    std::size_t extended = 0;
    unsigned flags = 0;
    std::uint32_t width = 0, height = 0;
    for (std::size_t pos = 12; pos < file.size();) {
        if (file.size() - pos < 8) throw std::invalid_argument("Truncated WebP header");
        const auto type = file.subspan(pos, 4);
        const auto size = le32(file.subspan(pos + 4, 4));
        const auto padded = std::size_t(size) + (size & 1);
        if (padded > file.size() - pos - 8) throw std::invalid_argument("Truncated WebP chunk");
        const auto payload = file.subspan(pos + 8, size);
        const auto end = pos + 8 + padded;
        if (starts(type, "XMP ")) track(parsed, payload, pos, end);
        if (starts(type, "VP8X")) {
            if (pos != 12 || size != 10) throw std::invalid_argument("Invalid extended WebP header");
            extended = pos;
        }
        if (starts(type, "VP8L") && size >= 5 && payload[0] == 0x2f) {
            const auto dims = le32(payload.subspan(1, 4));
            width = (dims & 0x3fff) + 1;
            height = ((dims >> 14) & 0x3fff) + 1;
            if (dims & (1u << 28)) flags |= 0x10;
        }
        if (starts(type, "VP8 ") && size >= 10 && payload[3] == 0x9d &&
            payload[4] == 0x01 && payload[5] == 0x2a) {
            width = (payload[6] | (payload[7] << 8)) & 0x3fff;
            height = (payload[8] | (payload[9] << 8)) & 0x3fff;
        }
        pos = end;
    }
    if (operation == 1) return Bytes(parsed.packet.begin(), parsed.packet.end());
    if (operation == 2 && (parsed.unrelated || !owned(xml)))
        throw std::invalid_argument("Invalid consent packet or existing unrelated XMP");
    Bytes out;
    out.reserve(file.size() + xml.size() + 32);
    append(out, file.first(12));
    if (!extended) {
        if (!width || !height) throw std::invalid_argument("Unsupported simple WebP");
        append(out, "VP8X");
        putLittle(out, 10, 4);
        putLittle(out, flags, 4);
        putLittle(out, width - 1, 3);
        putLittle(out, height - 1, 3);
    }
    const auto end = parsed.start ? parsed.start : file.size();
    append(out, file.subspan(12, end - 12));
    if (parsed.start) append(out, file.subspan(parsed.end));
    if (operation == 2) {
        out[20] |= 4;
        append(out, "XMP ");
        putLittle(out, static_cast<std::uint32_t>(xml.size()), 4);
        append(out, xml);
        if (xml.size() & 1) out.push_back(0);
    } else if (!parsed.unrelated) out[20] &= 251;
    const auto size = static_cast<std::uint32_t>(out.size() - 8);
    for (int i = 0; i < 4; ++i) out[4 + i] = static_cast<std::uint8_t>(size >> (i * 8));
    return out;
}

Bytes watermark(int operation, View pixels, View options) {
    constexpr std::array<std::uint8_t, 3> magic{'A','Z','C'};
    constexpr std::size_t length = 17; // magic, flags, ID (8 bytes), CRC32
    constexpr auto bits = length * 8 * 3;
    if (pixels.size() % 4 || pixels.size() / 4 < bits) {
        if (operation == 4) return {};
        throw std::invalid_argument("Image is too small for watermark");
    }
    Bytes packet, output;
    if (operation == 3) {
        if (options.size() != 9 || !maskValid(options.front()))
            throw std::invalid_argument("Invalid marker fields");
        packet.assign(magic.begin(), magic.end());
        packet.push_back(options.front() == 63 ? 2 : 1);
        append(packet, options);
        put32(packet, crc(packet));
        output.assign(pixels.begin(), pixels.end());
    } else packet.resize(length);
    for (std::size_t bit = 0; bit < length * 8; ++bit) {
        unsigned votes = 0;
        for (std::size_t replicate = 0; replicate < 3; ++replicate) {
            const auto slot = replicate * length * 8 + bit;
            const auto count = pixels.size() / 4;
            auto p = slot * count / bits;
            const auto end = (slot + 1) * count / bits;
            while (p < end && pixels[p * 4 + 3] != 255) ++p;
            if (p == end) {
                if (operation == 4) return {};
                throw std::invalid_argument("Watermark requires opaque pixels across the image");
            }
            const auto channel = p * 4 + 2;
            if (operation == 3) {
                output[channel] = (output[channel] & 254) | ((packet[bit / 8] >> (bit % 8)) & 1);
            } else votes += pixels[channel] & 1;
        }
        if (operation == 4 && votes >= 2) packet[bit / 8] |= 1u << (bit % 8);
    }
    if (operation == 3) return output;
    if (!std::equal(magic.begin(), magic.end(), packet.begin()) || !maskValid(packet[4]) ||
        packet[3] != (packet[4] == 63 ? 2 : 1) ||
        be32(View(packet).last(4)) != crc(View(packet).first(13))) return {};
    return Bytes(packet.begin() + 4, packet.begin() + 13);
}
}

Bytes transform(int operation, View input, View options) {
    if (operation >= 0 && operation <= 2) {
        if (input.size() >= 12 && starts(input, "RIFF") && starts(input.subspan(8), "WEBP"))
            return webp(operation, input, options);
        return metadata(operation, input, options);
    }
    if (operation == 3 || operation == 4) return watermark(operation, input, options);
    if (operation == 5) return Bytes(universalDeclaration.begin(), universalDeclaration.end());
    if (operation == 6) {
        Bytes xml;
        append(xml, "<az:AIConsent>");
        append(xml, universalPolicy);
        append(xml, "</az:AIConsent><xmpRights:UsageTerms xmlns:xmpRights=\"http://ns.adobe.com/xap/1.0/rights/\"><rdf:Alt><rdf:li xml:lang=\"x-default\">");
        append(xml, universalDeclaration);
        append(xml, "</rdf:li></rdf:Alt></xmpRights:UsageTerms>");
        return xml;
    }
    if (operation >= 7 && operation <= 10) return pixelConsent(operation, input, options);
    if (operation == 11) return maximumConsent(input, options);
    throw std::invalid_argument("Invalid consent operation");
}
}
