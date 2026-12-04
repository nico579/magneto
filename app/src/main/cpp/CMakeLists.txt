# Le pont JNI de la transcription, lié à whisper.cpp (sous-module à la racine
# du dépôt, épinglé sur une release). whisper.cpp est intégré par son propre
# CMake (add_subdirectory), la manière qu'il documente pour servir de
# bibliothèque, plutôt qu'en recopiant la liste de ses sources comme
# l'exemple whisper.android : une mise à jour du sous-module n'oblige pas à
# retoucher ce fichier.
cmake_minimum_required(VERSION 3.22)
project(magneto_transcription C CXX)

set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
# Une seule bibliothèque partagée dans l'APK : whisper et ggml y sont liés statiquement.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
# OpenMP obligerait à embarquer libomp.so ; ggml a son propre groupe de fils.
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
# Pas d'optimisation pour la machine qui compile : le code tourne sur le téléphone.
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../../../whisper.cpp whisper EXCLUDE_FROM_ALL)

add_library(magneto_transcription SHARED transcription.c)
target_link_libraries(magneto_transcription whisper log)
target_compile_options(magneto_transcription PRIVATE -Wall)
