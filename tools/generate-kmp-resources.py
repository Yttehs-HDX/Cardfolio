#!/usr/bin/env python3
import pathlib
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
ANDROID_RES = ROOT / "app/src/androidMain/res"
IOS_RES = ROOT / "app/src/iosMain/composeResources"
COMMON_KOTLIN = ROOT / "app/src/commonMain/kotlin/com/shettydev/cardfolio"
ANDROID_KOTLIN = ROOT / "app/src/androidMain/kotlin/com/shettydev/cardfolio"
IOS_KOTLIN = ROOT / "app/src/iosMain/kotlin/com/shettydev/cardfolio"

keys = {"string": set(), "plurals": set()}
xml_files = []
for folder in sorted(ANDROID_RES.glob("values*")):
    for path in sorted(folder.glob("*.xml")):
        root = ET.parse(path).getroot()
        found = False
        for child in root:
            kind = child.tag
            name = child.get("name")
            if kind in keys and name:
                keys[kind].add(name)
                found = True
        if found:
            xml_files.append((folder.name, path))

check_only = "--check" in sys.argv
resource_outputs = [
    (IOS_RES / folder / path.name, path.read_bytes())
    for folder, path in xml_files
]
if not check_only:
    for destination, content in resource_outputs:
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(content)

def properties(kind):
    return "\n".join(f"        val {name}: ResourceId" for name in sorted(keys[kind]))

common = """package com.shettydev.cardfolio

import androidx.compose.runtime.Composable

expect class ResourceId

@Composable
expect fun stringResource(id: ResourceId, vararg args: Any): String

@Composable
expect fun pluralStringResource(id: ResourceId, quantity: Int, vararg args: Any): String

expect object AppLocale {
    fun currentLocale(): String
    fun deviceLocale(): String
    fun text(id: ResourceId, vararg args: Any): String
    fun quantityText(id: ResourceId, quantity: Int, vararg args: Any): String
}

expect object CardfolioResources {
    object string {
%s
    }

    object plurals {
%s
    }
}
""" % (properties("string"), properties("plurals"))

android = """package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource as androidPluralStringResource
import androidx.compose.ui.res.stringResource as androidStringResource

actual typealias ResourceId = Int

@Composable
actual fun stringResource(id: ResourceId, vararg args: Any): String =
    androidStringResource(id, *args)

@Composable
actual fun pluralStringResource(id: ResourceId, quantity: Int, vararg args: Any): String =
    androidPluralStringResource(id, quantity, *args)

actual object CardfolioResources {
    actual object string {
%s
    }

    actual object plurals {
%s
    }
}
""" % (
    "\n".join(f"        actual val {name}: ResourceId = com.shettydev.cardfolio.R.string.{name}" for name in sorted(keys["string"])),
    "\n".join(f"        actual val {name}: ResourceId = com.shettydev.cardfolio.R.plurals.{name}" for name in sorted(keys["plurals"])),
)

ios = """package com.shettydev.cardfolio

import androidx.compose.runtime.Composable
import com.shettydev.cardfolio.resources.*
import com.shettydev.cardfolio.resources.Res
import org.jetbrains.compose.resources.pluralStringResource as composePluralStringResource
import org.jetbrains.compose.resources.stringResource as composeStringResource
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource

actual open class ResourceId

data class IosResourceId(
    val string: StringResource? = null,
    val plural: PluralStringResource? = null,
) : ResourceId()

@Composable
actual fun stringResource(id: ResourceId, vararg args: Any): String {
    val resource = (id as IosResourceId).string ?: error("Expected a string resource")
    return composeStringResource(resource, *args)
}

@Composable
actual fun pluralStringResource(id: ResourceId, quantity: Int, vararg args: Any): String {
    val resource = (id as IosResourceId).plural ?: error("Expected a plural resource")
    return composePluralStringResource(resource, quantity, *args)
}

actual object CardfolioResources {
    actual object string {
%s
    }

    actual object plurals {
%s
    }
}
""" % (
    "\n".join(f"        actual val {name}: ResourceId = IosResourceId(string = Res.string.{name})" for name in sorted(keys["string"])),
    "\n".join(f"        actual val {name}: ResourceId = IosResourceId(plural = Res.plurals.{name})" for name in sorted(keys["plurals"])),
)

kotlin_outputs = [
    (COMMON_KOTLIN / "Resources.kt", common),
    (ANDROID_KOTLIN / "Resources.android.kt", android),
    (IOS_KOTLIN / "Resources.kt", ios),
]
if check_only:
    stale = [str(path.relative_to(ROOT)) for path, content in resource_outputs + kotlin_outputs if not path.exists() or path.read_bytes() != (content if isinstance(content, bytes) else content.encode())]
    if stale:
        raise SystemExit("Generated resources are stale: " + ", ".join(stale))
    print("Generated resources are current.")
else:
    for directory in (COMMON_KOTLIN, ANDROID_KOTLIN, IOS_KOTLIN):
        directory.mkdir(parents=True, exist_ok=True)
    for path, content in kotlin_outputs:
        path.write_text(content)
    print(f"Generated {len(keys['string'])} strings and {len(keys['plurals'])} plurals.")
