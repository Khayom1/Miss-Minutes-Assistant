"""Rebuild the full-detail Sitora model in the parent directory."""
from pathlib import Path

import face
import gltf
import hair
import limbs
import outfit


def main():
    texture = face.build()
    hair.build()
    outfit.build()
    limbs.build()
    gltf.write(Path(__file__).resolve().parent.parent / 'Sitora.glb', texture)


if __name__ == '__main__':
    main()
