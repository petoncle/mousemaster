package mousemaster;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class Licenses {

    private static final String[] documents =
            {"THIRD-PARTY-NOTICES.md", "LGPL-3.0.txt", "GPL-3.0.txt", "LGPL-2.1.txt",
             "Apache-2.0.txt", "EPL-2.0.txt", "MIT-SLF4J.txt", "MIT-jsoup.txt",
             "ISC-anyascii.txt", "MIT-GSL.txt", "MIT-nod.txt", "MIT-type_safe.txt",
             "MIT-HarfBuzz.txt", "libpng-2.0.txt", "Zlib.txt", "BSD-3-Clause-PCRE2.txt",
             "BSD-2-Clause-SLJIT.txt", "BSD-3-Clause-double-conversion.txt",
             "MIT-TinyCBOR.txt", "MIT-MD4C.txt", "BSD-3-Clause-easing-equations.txt",
             "MIT-WebGradients.txt", "BSD-2-Clause-image-scaling.txt",
             "X11-X-server-regions.txt", "FTL.txt", "Unicode-DFS-2016.txt",
             "Unicode-3.0.txt", "MIT-forkfd.txt", "BSD-3-Clause-Apple-event-loop.txt"};

    public static void print() throws IOException {
        for (String document : documents) {
            System.out.println("========== " + document + " ==========");
            System.out.println();
            try (InputStream inputStream = Licenses.class.getResourceAsStream(
                    "/licenses/" + document)) {
                System.out.println(
                        new String(inputStream.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

}
