package io.github.docweavekit.apibridge.archive;

import static io.github.docweavekit.apibridge.archive.ArchiveException.Kind.*;

import java.util.*;

final class Codecs {
  private final Map<ArchiveFormat, ArchiveCodec> codecs = new EnumMap<>(ArchiveFormat.class);
  private final ClassLoader loader;
  private boolean discovered;

  Codecs(ClassLoader loader, List<ArchiveCodec> explicit) throws ArchiveException {
    this.loader = loader;
    register(new JdkCodec(), false);
    for (ArchiveCodec codec : explicit) register(codec, false);
  }

  private void register(ArchiveCodec codec, boolean service) throws ArchiveException {
    for (ArchiveFormat type : codec.formats()) {
      if (service && overrides.contains(type)) continue;
      if (codecs.putIfAbsent(type, codec) != null)
        throw new ArchiveException(INVALID, "Duplicate codec for " + type);
    }
  }

  private final Set<ArchiveFormat> overrides = EnumSet.noneOf(ArchiveFormat.class);

  ArchiveCodec require(ArchiveFormat type) throws ArchiveException {
    if (!codecs.containsKey(type) && !discovered) {
      discovered = true;
      overrides.addAll(codecs.keySet());
      try {
        List<ArchiveCodec> providers = new ArrayList<>();
        ServiceLoader.load(ArchiveCodec.class, loader).forEach(providers::add);
        providers.sort(Comparator.comparing(c -> c.getClass().getName()));
        for (ArchiveCodec codec : providers) register(codec, true);
      } catch (ServiceConfigurationError | LinkageError e) {
        throw new ArchiveException(
            UNSUPPORTED, "Check apibridge-archive-commons installation", null, null, e);
      }
    }
    ArchiveCodec codec = codecs.get(type);
    if (codec == null)
      throw new ArchiveException(UNSUPPORTED, "Install apibridge-archive-commons for " + type);
    return codec;
  }
}
