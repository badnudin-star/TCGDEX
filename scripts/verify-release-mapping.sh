#!/usr/bin/env bash
set -euo pipefail

mapping_file="${1:-app/build/outputs/mapping/release/mapping.txt}"
if [[ ! -f "$mapping_file" ]]; then
  echo "ERROR: R8 mapping file not found: $mapping_file" >&2
  exit 1
fi

# Gson/Retrofit models are reflected at runtime; their names must survive R8.
# (The former TCGdex DTOs were removed as dead code with the TCGdexApi cleanup;
# only the PokéAPI surface remains in data.api.)
classes=(
  'com.pokemontcg.sammlung.data.api.PokeApi'
  'com.pokemontcg.sammlung.data.api.PokemonListResponse'
  'com.pokemontcg.sammlung.data.api.PokemonResult'
)

for class_name in "${classes[@]}"; do
  if ! grep -Fqx -- "$class_name -> $class_name:" "$mapping_file"; then
    echo "ERROR: R8 renamed or omitted required API model: $class_name" >&2
    exit 1
  fi
done

echo "OK: all ${#classes[@]} Gson/Retrofit API types retain their names in R8 mapping."
