#pragma once
#include <string>
#include <vector>

// What is written in the packages of apps (.msix, .appx) and in bundles of them, as Microsoft documents their manifests. Only
// reads text: files::package (files.cpp) does the rest.
namespace appx {

struct App {
    std::wstring name, executable;  // the name is empty where the package has it in its resources; the path is in the package
};

struct Package {
    std::wstring id, publisher, name;
    std::vector<App> apps;        // those that are ordinary programs of the desktop, and are to be in Start
    bool other_apps = false;      // it has some that need the app platform
    bool needs_framework = false;  // its windows are made with a package of Microsoft's that is not in it
};

bool read(const std::string &manifest, Package &out);

// The package in a bundle that suits the computer best, empty if none does.
std::wstring choose(const std::string &bundle_manifest, bool arm64);

}
