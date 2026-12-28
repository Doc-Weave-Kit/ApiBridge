# Optional codecs

This Java 8 service provider links to Apache Commons Compress 1.28.0 (Apache-2.0)
and XZ for Java 1.13 (0BSD). The runtime graph also includes Commons IO 2.20.0,
Codec 1.19.0 and Lang 3.18.0 (Apache-2.0). No dependency is shaded or redistributed
in this thin JAR. Keep dependency licenses and NOTICE files with any bundled distribution.

Review [Apache advisories](https://commons.apache.org/proper/commons-compress/security.html),
[format limitations](https://commons.apache.org/proper/commons-compress/limitations.html)
and [XZ releases](https://tukaani.org/xz/java.html) when upgrading. Check the effective
versions in your application, especially in shared servlet containers. Test on Java 8.

The provider uses sequential entries over a seekable 7Z source, including solid blocks.
Decoder memory limits apply where Commons exposes them (7Z and XZ). No passwords,
split volumes, sparse TAR, links, devices, anti-items or unnamed 7Z entries.
TAR extension headers are limited to 1 MiB each and eight consecutive records.
