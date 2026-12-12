"""Synthetic coverage of the pack transformation. No game files required."""
import hashlib
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import patch_photon as compat


class ShaderPackTest(unittest.TestCase):
    def setUp(self):
        folder = TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.source = Path(folder.name) / "input.zip"
        self.output = Path(folder.name) / "output.zip"
        self.fixture = {
            compat.IDS: b"entity.10033 = allay\n",
            "notice": b"keep bytes and file names",
            "extra.bin": bytes(range(256)),
        }
        program = (b"flat out mat3 tbn;\ntbn           = get_tbn_matrix();\n"
                   b"flat in mat3 tbn;\nvec3 face = tbn[2];\nnormal = tbn * normal;")
        for path in (compat.SOLID, compat.TRANSLUCENT):
            self.fixture[path] = program

    def make_fixture(self):
        with ZipFile(self.source, "w") as archive:
            for name, content in self.fixture.items():
                archive.writestr(name, content)
        return hashlib.sha256(self.source.read_bytes()).hexdigest()

    def test_only_unit_normals(self):
        digest = self.make_fixture()
        with patch.object(compat, "SOURCE_SHA256", digest):
            compat.build(self.source, self.output)
        self.assertEqual(hashlib.sha256(self.source.read_bytes()).hexdigest(), digest)
        with ZipFile(self.output) as changed:
            self.assertEqual(changed.namelist(), list(self.fixture))
            self.assertEqual({name for name in changed.namelist()
                              if changed.read(name) != self.fixture[name]}, compat.FILES)
            self.assertIn(b"entity.8999 = capsulearena:unit", changed.read(compat.IDS))
            for path, suffix in ((compat.SOLID, ""), (compat.TRANSLUCENT, "_TRANSLUCENT")):
                text = changed.read(path).decode()
                guard = "#if defined PROGRAM_GBUFFERS_ENTITIES" + suffix + "\n"
                self.assertEqual(text.count(guard), 3)
                self.assertIn("entityId == 8999", text)
                self.assertIn("if (caSmooth == 0) return tbn[2];", text)
                self.assertIn("smooth in vec3 caVertexNormal;", text)
                self.assertIn("vec3 face = caReadNormal();", text)
                self.assertIn("mat3(tbn[0], tbn[1], caReadNormal()) * normal", text)

    def test_unknown_input_rejected(self):
        self.make_fixture()
        with self.assertRaises(ValueError):
            compat.build(self.source, self.output)
        self.assertFalse(self.output.exists())

    def test_cannot_overwrite_source_or_existing_pack(self):
        digest = self.make_fixture()
        self.output.write_bytes(b"already installed")
        with patch.object(compat, "SOURCE_SHA256", digest):
            for output in (self.source, self.output):
                with self.assertRaises(FileExistsError):
                    compat.build(self.source, output)
        self.assertEqual(self.output.read_bytes(), b"already installed")
        self.assertEqual(hashlib.sha256(self.source.read_bytes()).hexdigest(), digest)

    def test_conflicting_mapping_rejected(self):
        self.fixture[compat.IDS] += b"entity.8999 = other:thing\n"
        with patch.object(compat, "SOURCE_SHA256", self.make_fixture()):
            with self.assertRaises(ValueError):
                compat.build(self.source, self.output)
        self.assertFalse(self.output.exists())

    def test_incompatible_shader_rejected(self):
        self.fixture[compat.TRANSLUCENT] = b"void main() {}"
        with patch.object(compat, "SOURCE_SHA256", self.make_fixture()):
            with self.assertRaises(ValueError):
                compat.build(self.source, self.output)
        self.assertFalse(self.output.exists())


if __name__ == "__main__":
    unittest.main()
