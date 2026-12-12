import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;
import morfologik.fsa.builders.CFSA2Serializer;
import morfologik.fsa.builders.FSABuilder;
import morfologik.stemming.Dictionary;
import morfologik.stemming.DictionaryLookup;
import morfologik.stemming.EncoderType;
import static java.nio.charset.StandardCharsets.UTF_8;

class CompileLemmas {
    public static void main(String[] args) throws Exception {
        for (int i = 1; i < args.length; i++) compile(Path.of(args[0]), args[i]);
    }

    static void compile(Path output, String language) throws Exception {
        var forms = new HashMap<String, Set<String>>();
        for (String line : Files.readAllLines(Path.of(language + ".txt"))) {
            var normalized = line.replace("\uFEFF", "").replace('’', '\'').toLowerCase(Locale.ROOT);
            var pair = Normalizer.normalize(normalized, Normalizer.Form.NFC).split("\t");
            forms.computeIfAbsent(pair[1], key -> new HashSet<>()).add(pair[0]);
        }

        // Each sorted FSA record holds the surface form, separator and suffix edit to recover the lemma.
        var encoder = EncoderType.SUFFIX.get();
        var records = new ArrayList<byte[]>();
        forms.forEach((word, lemmas) -> {
            byte[] key = word.getBytes(UTF_8);
            for (String lemma : lemmas) {
                var edit = encoder.encode(null, ByteBuffer.wrap(key), ByteBuffer.wrap(lemma.getBytes(UTF_8)));
                var record = ByteBuffer.allocate(key.length + 1 + edit.remaining());
                records.add(record.put(key).put((byte) '|').put(edit).array());
            }
        });
        records.sort(Arrays::compareUnsigned);
        var bytes = new ByteArrayOutputStream();
        new CFSA2Serializer().serialize(FSABuilder.build(records), bytes);
        var data = bytes.toByteArray();

        try (var info = Files.newInputStream(output.resolve("lemma.info"))) {
            var lookup = new DictionaryLookup(Dictionary.read(new ByteArrayInputStream(data), info));
            forms.forEach((word, expected) -> {
                var actual = new HashSet<String>();
                for (var match : lookup.lookup(word)) actual.add(match.getStem().toString());
                if (!actual.equals(expected)) throw new IllegalStateException("Mismatch for " + word);
            });
        }
        Files.write(output.resolve(language + ".dict"), data);
        System.out.printf("%s: verified %,d forms, %,d bytes%n", language, forms.size(), data.length);
    }
}
