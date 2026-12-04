package com.branwilliams.bundi.engine.util;

import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;

public enum IOUtils {
    INSTANCE;

    private static final Logger LOG = LoggerFactory.getLogger(IOUtils.class);

    private static final String NEWLINE = "\n";

    /**
     * Reads the contents of a file with the newline character (\n) as the delimiter.
     *
     * @see IOUtils#readFile(File, String, String)
     */
    public static String readFile(Path file, String defaultText) {
        return readFile(file.toFile(), defaultText, NEWLINE);
    }

    /**
     * Reads the contents of a file with the newline character (\n) as the delimiter.
     *
     * @see IOUtils#readFile(File, String, String)
     */
    public static String readFile(Path directory, String file, String defaultText) {
        return readFile(directory.resolve(file).toFile(), defaultText, NEWLINE);
    }

    /**
     * @see IOUtils#readFile(File, String, String)
     */
    public static String readFile(Path directory, String file, String defaultText, String delimiter) {
        return readFile(directory.resolve(file).toFile(), defaultText, delimiter);
    }

    /**
     * Reads the contents of a file with the newline character (\n) as the delimiter.
     *
     * @see IOUtils#readFile(File, String, String)
     */
    public static String readFile(String filePath, String defaultText) {
        return readFile(new File(filePath), defaultText, NEWLINE);
    }

    /**
     * @see IOUtils#readFile(File, String, String)
     */
    public static String readFile(String filePath, String defaultText, String delimiter) {
        return readFile(new File(filePath), defaultText, delimiter);
    }

    /**
     * Reads the contents of a file with the newline character (\n) as the delimiter.
     *
     * @see IOUtils#readFile(File, String, String)
     */
    public static String readFile(File file, String defaultText) {
        return readFile(file, defaultText, NEWLINE);
    }

    /**
     * Reads the contents of a file, line by line, into a string. If the file cannot be read, a default string is
     * returned. The lines of the file are concatenated into one string, where each line is separated by a delimiter.
     *
     * @param file        The {@link File} to read from.
     * @param defaultText The default String returned if the file could not be read.
     * @param delimiter   The delimiter used to separate each line read from the file.
     * @return The contents of the file, as a string, with each line separated by some delimiter. If the file is unable
     * to be read, then some default text is returned.
     */
    public static String readFile(File file, String defaultText, String delimiter) {
        if (file == null) {
            LOG.error("Unable to read null file");
            return defaultText;
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            defaultText = reader.lines().collect(Collectors.joining(delimiter));
        } catch (IOException e) {
            LOG.error(String.format("Unable to read file '%s', error: %s", file, e.getMessage()));
        }

        return defaultText;
    }

    public static String readResource(String fileName, String defaultText) {
        return readResource(fileName, defaultText, NEWLINE);
    }

    public static String readResource(String fileName, String defaultText, String delimiter) {
        if (fileName == null) {
            LOG.error("Unable to read null fileName");
            return defaultText;
        }

        InputStream inputStream = getResourceAsInputStream(fileName);
        if (inputStream == null) {
            LOG.error("Unable to find resource: {}", fileName);
            return defaultText;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream))) {
            defaultText = reader.lines().collect(Collectors.joining(delimiter));
        } catch (IOException e) {
            LOG.error("Unable to read file '{}', error: {}", fileName, e.getMessage());
        }

        return defaultText;
    }

    /**
     * Reads the specified resource and returns the raw data as a ByteBuffer.
     *
     * @param resource   the resource to read
     * @param bufferSize the initial buffer size
     * @return the resource data
     * @throws IOException if an IO error occurs
     * @author LWJGL
     * @author Spasi
     */
    public static ByteBuffer readResourceAsByteBuffer(String resource, int bufferSize) throws IOException {
        ByteBuffer buffer;

        Path path = Paths.get(resource);
        if (Files.isReadable(path)) {
            try (SeekableByteChannel fc = Files.newByteChannel(path)) {
                buffer = MemoryUtil.memAlloc((int) fc.size() + 1);
                int read;
                do {
                    read = fc.read(buffer);
                } while (read != -1);
            }
        } else {
            try (
                    InputStream source = getResourceAsInputStream(resource);
                    ReadableByteChannel rbc = Channels.newChannel(source)
            ) {
                buffer = MemoryUtil.memAlloc(bufferSize);

                while (true) {
                    int bytes = rbc.read(buffer);
                    if (bytes == -1) {
                        break;
                    }
                    if (buffer.remaining() == 0) {
                        buffer = resizeBuffer(buffer, buffer.capacity() * 3 / 2); // 50%
                    }
                }
            }
        }

        buffer.flip();
        return buffer;
    }

    /**
     * Creates a new buffer with the capacity provided, copies the old buffer into the new one, and frees the old one.
     * */
    private static ByteBuffer resizeBuffer(ByteBuffer buffer, int newCapacity) {
        ByteBuffer newBuffer = MemoryUtil.memAlloc(newCapacity);
        buffer.flip();
        newBuffer.put(buffer);
        MemoryUtil.memFree(buffer);
        return newBuffer;
    }


    /**
     * Lists the resource paths directly under the given classpath directory.
     * Works for both exploded directories and JAR files.
     * Returns paths in the form "directory/filename" suitable for passing back to
     * {@link #getResourceAsInputStream(String)} or {@link #readResourceAsByteBuffer(String, int)}.
     *
     * @param directory the classpath directory to list (no leading or trailing slash)
     * @return sorted list of resource paths, or an empty list if none found
     */
    public static List<String> listResources(String directory) {
        URL url = getResourceAsUrl(directory);
        if (url == null) {
            LOG.warn("Resource directory not found on classpath: {}", directory);
            return Collections.emptyList();
        }

        List<String> results = new ArrayList<>();
        try {
            if ("file".equals(url.getProtocol())) {
                File dir = new File(url.toURI());
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (f.isFile()) {
                            results.add(directory + "/" + f.getName());
                        }
                    }
                }
            } else if ("jar".equals(url.getProtocol())) {
                JarURLConnection connection = (JarURLConnection) url.openConnection();
                String entryPrefix = connection.getEntryName() + "/";
                try (JarFile jar = connection.getJarFile()) {
                    for (JarEntry entry : Collections.list(jar.entries())) {
                        String name = entry.getName();
                        if (name.startsWith(entryPrefix) && !name.equals(entryPrefix) && !entry.isDirectory()) {
                            results.add(name);
                        }
                    }
                }
            }
        } catch (IOException | URISyntaxException e) {
            LOG.error("Failed to list resources in directory '{}': {}", directory, e.getMessage());
        }

        Collections.sort(results);
        return results;
    }

    public static Path getResourceAsPath(String resource) {
        URL res = getResourceAsUrl(resource);
        try {
            return Paths.get(res.toURI());
        } catch (URISyntaxException e) {
            LOG.error("Unable to find resource");
            return null;
        }
    }

    /**
     *
     * */
    public static InputStream getResourceAsInputStream(String resource) {
        return tryEachClassLoader((classLoader) -> classLoader.getResourceAsStream(resource));
    }

    /**
     *
     * */
    public static URL getResourceAsUrl(String resource) {
        return tryEachClassLoader((classLoader) -> classLoader.getResource(resource));
    }

    /**
     * Taken and modified from the following:
     *
     * https://stackoverflow.com/a/3862134
     *
     * */
    private static <T> T tryEachClassLoader(Function<ClassLoader,T> classLoaderFunction) {
        T value;

        // Try with the current thread context ClassLoader.
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader != null) {
            value = classLoaderFunction.apply(classLoader);
            if (value != null) {
                return value;
            }
        }

        // Let us now try with the ClassLoader that loaded this class.
        classLoader = IOUtils.class.getClassLoader();
        if (classLoader != null) {
            value = classLoaderFunction.apply(classLoader);
            if (value != null) {
                return value;
            }
        }

        return classLoaderFunction.apply(ClassLoader.getSystemClassLoader());
    }
}
