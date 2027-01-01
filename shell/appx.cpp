#include "appx.hpp"

#include <windows.h>

#include <utility>

namespace appx {

namespace {

std::wstring wide(const std::string &s) {
    const int n = MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), nullptr, 0);
    std::wstring w(static_cast<size_t>(n > 0 ? n : 0), 0);
    if (n > 0) MultiByteToWideChar(CP_UTF8, 0, s.data(), static_cast<int>(s.size()), w.data(), n);
    return w;
}

// &amp; and the like, and characters by their number.
std::string plain(const std::string &s) {
    static constexpr std::pair<const char *, char> kNames[] = {{"amp", '&'}, {"lt", '<'}, {"gt", '>'}, {"quot", '"'}, {"apos", '\''}};
    std::string out;
    for (size_t i = 0; i < s.size(); ++i) {
        const size_t end = s[i] == '&' ? s.find(';', i) : std::string::npos;
        if (end == std::string::npos) {
            out += s[i];
            continue;
        }
        const std::string name = s.substr(i + 1, end - i - 1);
        unsigned long c = 0;
        if (name.size() > 1 && name[0] == '#') c = name[1] == 'x' ? strtoul(name.c_str() + 2, nullptr, 16) : strtoul(name.c_str() + 1, nullptr, 10);
        for (const auto &[known, is] : kNames)
            if (name == known) c = static_cast<unsigned char>(is);
        if (!c || c > 0x10FFFF) {
            out += s[i];
            continue;
        }
        if (c < 0x80) out += static_cast<char>(c);
        else if (c < 0x800) out += {static_cast<char>(0xC0 | c >> 6), static_cast<char>(0x80 | (c & 63))};
        else if (c < 0x10000) out += {static_cast<char>(0xE0 | c >> 12), static_cast<char>(0x80 | (c >> 6 & 63)), static_cast<char>(0x80 | (c & 63))};
        else out += {static_cast<char>(0xF0 | c >> 18), static_cast<char>(0x80 | (c >> 12 & 63)), static_cast<char>(0x80 | (c >> 6 & 63)), static_cast<char>(0x80 | (c & 63))};
        i = end;
    }
    return out;
}

constexpr char kSpace[] = " \t\r\n";

// One tag after the other, without the prefixes of namespaces. Comments and the like are passed over.
struct Reader {
    const std::string &xml;
    size_t at = 0;
    std::string name, attributes;
    bool closing = false, empty = false;

    bool next() {
        while ((at = xml.find('<', at)) != std::string::npos) {
            for (const auto &[begin, end] : {std::pair{"<!--", "-->"}, std::pair{"<![CDATA[", "]]>"}, std::pair{"<?", "?>"}, std::pair{"<!", ">"}}) {
                if (xml.compare(at, strlen(begin), begin)) continue;
                const size_t over = xml.find(end, at + strlen(begin));
                if (over == std::string::npos) return false;
                at = over + strlen(end);
                goto again;
            }
            {
                size_t end = at + 1;
                for (char quote = 0; end < xml.size() && (quote || xml[end] != '>'); ++end) {
                    if (quote) quote = xml[end] == quote ? 0 : quote;
                    else if (xml[end] == '"' || xml[end] == '\'') quote = xml[end];
                }
                if (end >= xml.size()) return false;
                std::string tag = xml.substr(at + 1, end - at - 1);
                at = end + 1;
                closing = !tag.empty() && tag.front() == '/';
                empty = !tag.empty() && tag.back() == '/';
                if (closing) tag.erase(0, 1);
                if (empty) tag.pop_back();
                const size_t stop = std::min(tag.find_first_of(kSpace), tag.size());
                name = tag.substr(0, stop);
                name.erase(0, name.find(':') + 1);  // none: npos + 1 is 0
                attributes = tag.substr(stop);
                return true;
            }
        again:;
        }
        return false;
    }

    // Of an attribute, whatever its namespace.
    std::string operator[](const char *wanted) const {
        for (size_t i = 0;;) {
            i = attributes.find_first_not_of(kSpace, i);
            const size_t is = i == std::string::npos ? i : attributes.find('=', i);
            if (is == std::string::npos) return {};
            const size_t from = attributes.find_first_of("\"'", is);
            const size_t to = from == std::string::npos ? from : attributes.find(attributes[from], from + 1);
            if (to == std::string::npos) return {};
            std::string key = attributes.substr(i, attributes.find_first_of(" \t\r\n=", i) - i);
            key.erase(0, key.find(':') + 1);
            if (key == wanted) return plain(attributes.substr(from + 1, to - from - 1));
            i = to + 1;
        }
    }

    std::string text() const {
        const std::string raw = xml.substr(at, xml.find('<', at) - at);
        const size_t from = raw.find_first_not_of(kSpace);
        return from == std::string::npos ? "" : plain(raw.substr(from, raw.find_last_not_of(kSpace) - from + 1));
    }
};

// ms-resource:NAME is a word in resources.pri, in every language.
std::wstring name_of(const std::string &s) { return s.rfind("ms-resource:", 0) == 0 ? L"" : wide(s); }

}  // namespace

bool read(const std::string &manifest, Package &out) {
    out = {};
    Reader r{manifest};
    std::string inside;  // the last of Properties and Applications that is open
    App app;
    bool desktop = false, listed = true, open = false;
    const auto done = [&] {
        if (!open) return;
        open = false;
        if (!desktop) out.other_apps = true;
        else if (listed && !app.executable.empty()) out.apps.push_back(app);
    };
    while (r.next()) {
        if (r.closing) {
            if (r.name == "Application") done();
            if (r.name == inside) inside.clear();
            continue;
        }
        if ((r.name == "Properties" || r.name == "Applications") && !r.empty) inside = r.name;
        else if (r.name == "Identity" && out.id.empty()) {
            out.id = wide(r["Name"]);
            out.publisher = wide(r["Publisher"]);
        } else if (r.name == "DisplayName" && inside == "Properties") out.name = name_of(r.text());
        else if (r.name == "PackageDependency") {
            const std::string what = r["Name"];
            for (const char *framework : {"Microsoft.WindowsAppRuntime.", "Microsoft.UI.Xaml.", "Microsoft.WinJS."})
                out.needs_framework |= what.rfind(framework, 0) == 0;
        } else if (r.name == "Application" && inside == "Applications") {
            const std::string behavior = r["RuntimeBehavior"];
            desktop = r["EntryPoint"] == "Windows.FullTrustApplication" || r["TrustLevel"] == "mediumIL" || behavior == "packagedClassicApp" ||
                      behavior == "win32App";
            listed = open = true;
            app = {L"", wide(r["Executable"])};
            if (r.empty) done();
        } else if (r.name == "VisualElements" && open) {
            app.name = name_of(r["DisplayName"]);
            listed = r["AppListEntry"] != "none";
        }
    }
    return !out.id.empty();
}

std::wstring choose(const std::string &bundle_manifest, bool arm64) {
    // What is for any processor comes without an architecture, too.
    static constexpr const char *kArm64[] = {"arm64", "neutral", "x64", "x86"}, *kX64[] = {"x64", "neutral", "x86"};
    const char *const *order = arm64 ? kArm64 : kX64;
    const int count = arm64 ? 4 : 3;
    int best = count;
    std::wstring file;
    for (Reader r{bundle_manifest}; r.next();) {
        if (r.closing || r.name != "Package" || r["Type"] != "application") continue;
        std::string is = r["Architecture"];
        if (is.empty()) is = "neutral";
        for (int i = 0; i < best; ++i)
            if (is == order[i]) {
                best = i;
                file = wide(r["FileName"]);
                break;
            }
    }
    return file;
}

}  // namespace appx
