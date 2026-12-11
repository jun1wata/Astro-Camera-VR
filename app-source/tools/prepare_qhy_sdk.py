
"""Prepare pinned, locally obtained QHY files outside the source tree."""

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import shutil
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def digest(path):
    with path.open("rb") as handle:
        return hashlib.file_digest(handle, "sha256").hexdigest()


def prepare(source, archive, dependencies):
    lock = json.loads((source / "config/qhy-sdk.json").read_text(encoding="utf-8"))
    if source == dependencies or source in dependencies.parents or dependencies in source.parents:
        raise ValueError("Choose an independent dependency directory.")
    if digest(archive) != lock["zipSha256"]:
        raise ValueError("Unknown QHY archive. Obtain the official ZIP and verify the release lock.")
    dependencies.mkdir(parents=True, exist_ok=True)
    root = dependencies / lock["workDirectory"]
    with TemporaryDirectory(dir=dependencies) as staging:
        stage = Path(staging) / "sdk"
        with ZipFile(archive) as sdk:
            names = sdk.namelist()
            if len(names) != len(set(names)):
                raise ValueError("Repeated paths inside the QHY ZIP.")
            for row in lock["entries"]:
                name = lock["archivePrefix"] + row["source"]
                target = PurePosixPath(row["target"])
                if target.is_absolute() or ".." in target.parts or ":" in row["target"] or "\\" in row["target"]:
                    raise ValueError("Invalid SDK destination in lock.")
                output = stage.joinpath(*target.parts)
                output.parent.mkdir(parents=True, exist_ok=True)
                with sdk.open(name) as original, output.open("xb") as copied:
                    shutil.copyfileobj(original, copied)
                if digest(output) != row["sha256"]:
                    raise ValueError(f"SDK member differs from its lock: {row['target']}")
        if root.exists():
            for row in lock["entries"]:
                existing = root / row["target"]
                if not existing.is_file() or digest(existing) != row["sha256"]:
                    raise ValueError("The existing SDK directory has different contents; choose a separate directory.")
        else:
            stage.rename(root)
    print(f"{lock['runtimeVersion']}: archive and {len(lock['entries'])} locked inputs verified.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", type=Path, required=True)
    parser.add_argument("--dependencies", type=Path, required=True)
    args = parser.parse_args()
    prepare(Path(__file__).resolve().parents[1], args.archive.resolve(), args.dependencies.resolve())
