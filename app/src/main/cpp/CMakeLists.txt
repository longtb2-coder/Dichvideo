cmake_minimum_required(VERSION 3.22.1)
project(vieneu_jni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(PREBUILT_DIR "${CMAKE_CURRENT_LIST_DIR}/prebuilt")
set(JNI_LIB_DIR "${CMAKE_CURRENT_LIST_DIR}/../jniLibs/arm64-v8a")

add_library(audiocpp SHARED IMPORTED)
set_target_properties(audiocpp PROPERTIES IMPORTED_LOCATION "${JNI_LIB_DIR}/libaudiocpp.so")

add_library(vieneu_jni SHARED vieneu_jni.cpp)
target_include_directories(vieneu_jni PRIVATE "${PREBUILT_DIR}/include")
find_library(log-lib log)
find_library(dl-lib dl)
target_link_libraries(vieneu_jni PRIVATE audiocpp ${log-lib} ${dl-lib})
