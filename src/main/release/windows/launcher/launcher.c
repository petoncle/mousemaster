// mousemaster.exe: runs mousemaster.dll, the native image, in this process. The first start of a
// build unpacks its libraries in a directory of the temp directory, and deletes the directories of
// the other builds that no instance uses. Packer.java writes the payload.
#define WIN32_LEAN_AND_MEAN
#define _CRT_SECURE_NO_WARNINGS
#include <windows.h>
#include <lmcons.h>
#include <stdio.h>
#include <stdlib.h>
#include <wchar.h>
#include "lzma.h"

#define TEMP_DIRECTORY_OPTION "--temp-directory="
#define ID_LENGTH 16
#define MAX_STREAM_COUNT 32

#pragma pack(push, 1)
typedef struct {
    DWORD packedSize, size, libraries;
    BYTE contextBits, positionBits, matchPositionBits, padding;
} Stream;

typedef struct {
    WCHAR path[64];
    DWORD size;
} File;

// The streams, the files and the packed bytes of the streams follow. The bytes of the unpacked
// streams, in a row, are the bytes of the files.
typedef struct {
    WCHAR id[ID_LENGTH + 1];
    DWORD streamCount, fileCount;
} Payload;
#pragma pack(pop)

typedef struct {
    const Stream *stream;
    const BYTE *packed;
    BYTE *unpacked;
} Unpacking;

static int fail(const char *action) {
    fprintf(stderr, "mousemaster cannot %s (error %lu)\n", action, GetLastError());
    return 1;
}

// Packer.java made the targets absolute.
static void makeCallsRelative(BYTE *bytes, int size) {
    for (int offset = 0; offset + 5 <= size; offset++) {
        if ((bytes[offset] & 0xFE) != 0xE8)
            continue;
        int *target = (int *) (bytes + offset + 1);
        int next = offset + 5;
        if (*target >= -next && *target < size)
            *target += *target >= 0 ? -next : size;
        offset += 4;
    }
}

static DWORD WINAPI unpackStream(void *parameter) {
    Unpacking *unpacking = parameter;
    const Stream *stream = unpacking->stream;
    Probabilities *probabilities = malloc(probabilitiesSize(stream->contextBits,
                                                            stream->positionBits));
    if (!probabilities)
        return ERROR_NOT_ENOUGH_MEMORY;
    decodeLzma(unpacking->packed, unpacking->unpacked, stream->size, stream->contextBits,
               stream->positionBits, stream->matchPositionBits, probabilities);
    free(probabilities);
    if (stream->libraries)
        makeCallsRelative(unpacking->unpacked, stream->size);
    return ERROR_SUCCESS;
}

static BOOL writeFile(const WCHAR *directory, const File *file, const BYTE *bytes) {
    WCHAR path[MAX_PATH];
    DWORD writtenSize;
    swprintf(path, MAX_PATH, L"%ls\\%ls", directory, file->path);
    for (WCHAR *end = path + wcslen(directory) + 1; (end = wcschr(end, L'\\')); end++) {
        *end = 0;
        CreateDirectoryW(path, NULL);
        *end = L'\\';
    }
    HANDLE handle = CreateFileW(path, GENERIC_WRITE, 0, NULL, CREATE_ALWAYS, 0, NULL);
    if (handle == INVALID_HANDLE_VALUE)
        return FALSE;
    BOOL written = WriteFile(handle, bytes, file->size, &writtenSize, NULL) &&
                   writtenSize == file->size;
    return CloseHandle(handle) && written;
}

static BOOL unpack(const Payload *payload, const WCHAR *directory) {
    const Stream *streams = (const Stream *) (payload + 1);
    const File *files = (const File *) (streams + payload->streamCount);
    const BYTE *packed = (const BYTE *) (files + payload->fileCount);
    SIZE_T size = 0;
    for (DWORD index = 0; index < payload->streamCount; index++)
        size += streams[index].size;
    BYTE *unpacked = VirtualAlloc(NULL, size, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!unpacked)
        return FALSE;
    Unpacking unpackings[MAX_STREAM_COUNT];
    HANDLE threads[MAX_STREAM_COUNT];
    size = 0;
    for (DWORD index = 0; index < payload->streamCount; index++) {
        unpackings[index] = (Unpacking) {&streams[index], packed, unpacked + size};
        packed += streams[index].packedSize;
        size += streams[index].size;
        threads[index] = CreateThread(NULL, 0, unpackStream, &unpackings[index], 0, NULL);
    }
    DWORD error = ERROR_SUCCESS;
    for (DWORD index = 0; index < payload->streamCount; index++) {
        DWORD streamError;
        WaitForSingleObject(threads[index], INFINITE);
        GetExitCodeThread(threads[index], &streamError);
        CloseHandle(threads[index]);
        if (streamError != ERROR_SUCCESS)
            error = streamError;
    }
    CreateDirectoryW(directory, NULL);
    const BYTE *bytes = unpacked;
    for (DWORD index = 0; index < payload->fileCount && error == ERROR_SUCCESS; index++) {
        if (!writeFile(directory, &files[index], bytes))
            error = GetLastError();
        bytes += files[index].size;
    }
    VirtualFree(unpacked, 0, MEM_RELEASE);
    SetLastError(error);
    return error == ERROR_SUCCESS;
}

static void deleteDirectory(const WCHAR *directory) {
    WCHAR path[MAX_PATH];
    WIN32_FIND_DATAW found;
    swprintf(path, MAX_PATH, L"%ls\\*", directory);
    HANDLE search = FindFirstFileW(path, &found);
    if (search == INVALID_HANDLE_VALUE)
        return;
    do {
        if (!wcscmp(found.cFileName, L".") || !wcscmp(found.cFileName, L".."))
            continue;
        swprintf(path, MAX_PATH, L"%ls\\%ls", directory, found.cFileName);
        if (found.dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT)
            continue;
        if (found.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY)
            deleteDirectory(path);
        else
            DeleteFileW(path);
    } while (FindNextFileW(search, &found));
    FindClose(search);
    RemoveDirectoryW(directory);
}

// An instance keeps the lock file of its directory open, so the file cannot be deleted.
static void deleteUnusedDirectories(const WCHAR *tempDirectory, const WCHAR *id) {
    WCHAR path[MAX_PATH], lockPath[MAX_PATH];
    WIN32_FIND_DATAW found;
    swprintf(path, MAX_PATH, L"%ls\\*", tempDirectory);
    HANDLE search = FindFirstFileW(path, &found);
    if (search == INVALID_HANDLE_VALUE)
        return;
    do {
        if (wcslen(found.cFileName) != ID_LENGTH ||
            wcsspn(found.cFileName, L"0123456789abcdef") != ID_LENGTH ||
            !wcscmp(found.cFileName, id))
            continue;
        swprintf(path, MAX_PATH, L"%ls\\%ls", tempDirectory, found.cFileName);
        swprintf(lockPath, MAX_PATH, L"%ls\\lock", path);
        if (DeleteFileW(lockPath))
            deleteDirectory(path);
    } while (FindNextFileW(search, &found));
    FindClose(search);
}

// The temp directory of MousemasterApplication.setTempDirectory.
static void findTempDirectory(int argc, char **argv, WCHAR *tempDirectory) {
    size_t optionLength = strlen(TEMP_DIRECTORY_OPTION);
    for (int index = 1; index < argc; index++)
        if (!strncmp(argv[index], TEMP_DIRECTORY_OPTION, optionLength)) {
            MultiByteToWideChar(CP_ACP, 0, argv[index] + optionLength, -1, tempDirectory, MAX_PATH);
            return;
        }
    WCHAR userName[UNLEN + 1];
    DWORD userNameSize = UNLEN + 1;
    GetUserNameW(userName, &userNameSize);
    int hashCode = 0;
    for (const WCHAR *character = userName; *character; character++) {
        if (*character > 0x7F) {
            // https://github.com/oracle/graal/issues/8095
            wcscpy(tempDirectory, L"mousemaster-temp");
            return;
        }
        hashCode = (int) (31u * (unsigned) hashCode + *character);
    }
    DWORD length = GetTempPathW(MAX_PATH, tempDirectory);
    swprintf(tempDirectory + length, MAX_PATH - length, L"mousemaster-%d", hashCode);
}

int main(int argc, char **argv) {
    const Payload *payload = LockResource(LoadResource(NULL,
            FindResourceW(NULL, L"PAYLOAD", (LPCWSTR) RT_RCDATA)));
    WCHAR tempDirectory[MAX_PATH], directory[MAX_PATH], path[MAX_PATH];
    findTempDirectory(argc, argv, path);
    GetFullPathNameW(path, MAX_PATH, tempDirectory, NULL);
    swprintf(directory, MAX_PATH, L"%ls\\%ls", tempDirectory, payload->id);
    if (GetFileAttributesW(directory) == INVALID_FILE_ATTRIBUTES) {
        CreateDirectoryW(tempDirectory, NULL);
        deleteUnusedDirectories(tempDirectory, payload->id);
        // The directory gets its name once it has all the files. When another instance is first,
        // its files are the same.
        swprintf(path, MAX_PATH, L"%ls-%lu", directory, GetCurrentProcessId());
        if (!unpack(payload, path))
            return fail("unpack its libraries in the temp directory");
        if (!MoveFileW(path, directory))
            deleteDirectory(path);
    }
    swprintf(path, MAX_PATH, L"%ls\\lock", directory);
    CreateFileW(path, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_ALWAYS, 0, NULL);
    swprintf(path, MAX_PATH, L"%ls\\mousemaster.dll", directory);
    HMODULE library = LoadLibraryExW(path, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
    if (!library)
        return fail("load mousemaster.dll");
    int (*runMain)(int, char **) = (int (*)(int, char **)) GetProcAddress(library, "run_main");
    // The first --temp-directory option wins.
    char option[sizeof(TEMP_DIRECTORY_OPTION) + 2 * MAX_PATH] = TEMP_DIRECTORY_OPTION;
    WideCharToMultiByte(CP_ACP, 0, directory, -1, option + strlen(TEMP_DIRECTORY_OPTION),
                        2 * MAX_PATH, NULL, NULL);
    char **arguments = calloc(argc + 2, sizeof(char *));
    arguments[0] = argv[0];
    arguments[1] = option;
    memcpy(arguments + 2, argv + 1, (argc - 1) * sizeof(char *));
    return runMain(argc + 1, arguments);
}
