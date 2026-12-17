"""校验发布 JAR 的 ZIP 完整性、加载器元数据与模组 class。"""
from __future__ import annotations

import argparse
import json
import re
import sys
import tomllib
import zipfile
from pathlib import Path


JAR_NAME_RE = re.compile(
    r"^(?P<mod_id>[^-]+)-v(?P<version>[^-]+)-mc(?P<minecraft>[^-]+)-"
    r"(?P<loader>fabric|forge|neoforge)\.jar$"
)


class InvalidArtifact(ValueError):
    """发布 JAR 内容不符合要求。"""


def load_project_properties(project_root: Path) -> dict[str, str]:
    """读取 Gradle 属性，避免校验规则与发布脚本各自维护一份预期值。"""
    properties_path = project_root / "gradle.properties"
    if not properties_path.is_file():
        raise ValueError(f"找不到 Gradle 属性文件：{properties_path}")
    properties: dict[str, str] = {}
    for line in properties_path.read_text(encoding="utf-8").splitlines():
        match = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)=(.*)$", line)
        if match:
            properties[match.group(1)] = match.group(2).strip()
    return properties


def read_json_metadata(archive: zipfile.ZipFile, name: str):
    """读取 JSON 元数据；格式损坏时给出具体的文件名。"""
    try:
        return json.loads(archive.read(name).decode("utf-8-sig"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise InvalidArtifact(f"{name} 不是有效的 UTF-8 JSON：{exc}") from exc


def read_toml_metadata(archive: zipfile.ZipFile, name: str) -> dict:
    """读取 Forge/NeoForge 的 TOML 元数据。"""
    try:
        return tomllib.loads(archive.read(name).decode("utf-8-sig"))
    except (UnicodeDecodeError, tomllib.TOMLDecodeError) as exc:
        raise InvalidArtifact(f"{name} 不是有效的 UTF-8 TOML：{exc}") from exc


def check_mod_entries(entries, *, metadata_name: str, mod_id: str, mod_version: str) -> None:
    """确认元数据声明了当前模组和当前版本。"""
    matches = [entry for entry in entries if str(entry.get("modId", entry.get("modid", ""))) == mod_id]
    if not matches:
        raise InvalidArtifact(f"{metadata_name} 未声明模组 {mod_id}")
    versions = {str(entry.get("version")) for entry in matches}
    if mod_version not in versions:
        raise InvalidArtifact(
            f"{metadata_name} 的模组版本与发布版本不一致：期望 {mod_version}，实际 {sorted(versions)}"
        )


def check_metadata(archive: zipfile.ZipFile, names: set[str], loader: str, mod_id: str, mod_version: str) -> None:
    """按加载器检查元数据文件存在、可解析，并包含正确的模组 ID 与版本。"""
    if loader == "fabric":
        metadata_name = "fabric.mod.json"
        if metadata_name not in names:
            raise InvalidArtifact("缺少 fabric.mod.json")
        metadata = read_json_metadata(archive, metadata_name)
        if not isinstance(metadata, dict):
            raise InvalidArtifact("fabric.mod.json 顶层必须是 JSON 对象")
        if metadata.get("id") != mod_id:
            raise InvalidArtifact(f"fabric.mod.json 的模组 ID 不是 {mod_id}")
        if str(metadata.get("version")) != mod_version:
            raise InvalidArtifact(
                f"fabric.mod.json 的模组版本与发布版本不一致：期望 {mod_version}，实际 {metadata.get('version')}"
            )
        return

    if loader == "neoforge":
        metadata_name = "META-INF/neoforge.mods.toml"
        if metadata_name not in names:
            raise InvalidArtifact(f"缺少 {metadata_name}")
        metadata = read_toml_metadata(archive, metadata_name)
        mods = metadata.get("mods")
        if not isinstance(mods, list):
            raise InvalidArtifact(f"{metadata_name} 缺少 [[mods]] 配置")
        check_mod_entries(mods, metadata_name=metadata_name, mod_id=mod_id, mod_version=mod_version)
        return

    # Forge 1.13+ 使用 mods.toml；更早的版本使用 mcmod.info。
    modern_name = "META-INF/mods.toml"
    if modern_name in names:
        metadata = read_toml_metadata(archive, modern_name)
        mods = metadata.get("mods")
        if not isinstance(mods, list):
            raise InvalidArtifact(f"{modern_name} 缺少 [[mods]] 配置")
        check_mod_entries(mods, metadata_name=modern_name, mod_id=mod_id, mod_version=mod_version)
        return

    legacy_name = "mcmod.info"
    if legacy_name not in names:
        raise InvalidArtifact("缺少 META-INF/mods.toml（旧版 Forge 应为 mcmod.info）")
    legacy = read_json_metadata(archive, legacy_name)
    if isinstance(legacy, dict):
        legacy = legacy.get("modList") or legacy.get("mods") or []
    if not isinstance(legacy, list):
        raise InvalidArtifact("mcmod.info 中没有模组信息")
    check_mod_entries(legacy, metadata_name=legacy_name, mod_id=mod_id, mod_version=mod_version)


def validate_jar(
    path: Path,
    *,
    mod_id: str,
    mod_version: str,
    minecraft_version: str,
    class_prefix: str,
) -> tuple[str, int]:
    """校验单个发布 JAR，返回加载器和模组自身 class 的数量。"""
    name_match = JAR_NAME_RE.fullmatch(path.name)
    if not name_match:
        raise InvalidArtifact("文件名不符合发布 JAR 命名规则")
    expected = {
        "mod_id": mod_id,
        "version": mod_version,
        "minecraft": minecraft_version,
    }
    for key, value in expected.items():
        if name_match.group(key) != value:
            raise InvalidArtifact(f"文件名的 {key} 与预期不一致：期望 {value}，实际 {name_match.group(key)}")
    loader = name_match.group("loader")

    try:
        with zipfile.ZipFile(path) as archive:
            bad_entry = archive.testzip()
            if bad_entry is not None:
                raise InvalidArtifact(f"ZIP 条目校验失败：{bad_entry}")
            names = set(archive.namelist())
            check_metadata(archive, names, loader, mod_id, mod_version)
            own_classes = [
                name for name in names if name.startswith(class_prefix) and name.endswith(".class")
            ]
            if not own_classes:
                raise InvalidArtifact(f"缺少模组自身的 class 文件（应以 {class_prefix} 开头）")
            return loader, len(own_classes)
    except InvalidArtifact:
        raise
    except (OSError, zipfile.BadZipFile) as exc:
        raise InvalidArtifact(f"不是有效的 ZIP/JAR：{exc}") from exc


def collect_jars(args: argparse.Namespace) -> list[Path]:
    """合并显式路径和目录扫描结果，去重并排序。"""
    jars = {path.resolve() for path in args.jars}
    if args.artifact_dir is not None:
        jars.update(path.resolve() for path in args.artifact_dir.glob("*.jar") if path.is_file())
    if not jars:
        locations = [str(args.artifact_dir)] if args.artifact_dir is not None else []
        locations.extend(str(path) for path in args.jars)
        raise InvalidArtifact(f"未找到要校验的发布 JAR：{', '.join(locations) or '未指定路径'}")
    return sorted(jars)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jars", nargs="*", type=Path, help="要校验的 JAR；也可以使用 --artifact-dir")
    parser.add_argument("--artifact-dir", type=Path, help="扫描该目录下的所有 *.jar")
    parser.add_argument("--project-root", type=Path, default=Path.cwd(), help="读取 gradle.properties 的项目根目录")
    parser.add_argument("--mod-id", help="覆盖 gradle.properties 中的 mod_id")
    parser.add_argument("--mod-version", help="覆盖 gradle.properties 中的 mod_version")
    parser.add_argument("--minecraft-version", help="覆盖 gradle.properties 中的 minecraft_version")
    parser.add_argument("--class-prefix", help="模组 class 的路径前缀；默认由 mod_group_id 转换")
    args = parser.parse_args(argv)

    try:
        properties = load_project_properties(args.project_root.resolve())
        mod_id = args.mod_id or properties.get("mod_id")
        mod_version = args.mod_version or properties.get("mod_version")
        minecraft_version = args.minecraft_version or properties.get("minecraft_version")
        missing = [
            name
            for name, value in (
                ("mod_id", mod_id),
                ("mod_version", mod_version),
                ("minecraft_version", minecraft_version),
            )
            if not value
        ]
        if missing:
            raise ValueError(f"缺少预期值：{', '.join(missing)}")
        if args.class_prefix:
            class_prefix = args.class_prefix.replace("\\", "/").rstrip("/") + "/"
        else:
            group_id = properties.get("mod_group_id")
            if not group_id:
                raise ValueError("缺少 mod_group_id，且未提供 --class-prefix")
            class_prefix = group_id.replace(".", "/") + "/"
        jars = collect_jars(args)
    except ValueError as exc:
        print(f"错误：{exc}", file=sys.stderr)
        return 1

    failures = 0
    for path in jars:
        try:
            loader, class_count = validate_jar(
                path,
                mod_id=mod_id,
                mod_version=mod_version,
                minecraft_version=minecraft_version,
                class_prefix=class_prefix,
            )
        except InvalidArtifact as exc:
            failures += 1
            print(f"[失败] {path}：{exc}", file=sys.stderr)
        else:
            print(f"[通过] {path.name}（{loader}，{class_count} 个模组 class）")

    if failures:
        print(f"发布 JAR 校验失败：{failures}/{len(jars)} 个文件不符合要求。", file=sys.stderr)
        return 1
    print(f"发布 JAR 校验通过：共 {len(jars)} 个文件。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
