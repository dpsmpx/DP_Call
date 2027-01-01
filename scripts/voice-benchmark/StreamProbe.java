// SPDX-License-Identifier: GPL-3.0-only
// Host-only probe for the actual Kotlin callback and JNI library, without Android or a network.
import com.dpsmpx.dpcall.webrtc.*;
import java.nio.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

class StreamProbe {
    public static void main(String[] args) throws Exception {
        System.load(Path.of("build/rnnoise/host.so").toAbsolutePath().toString());
        var root = Path.of(args[0]);
        var blob = Files.readAllBytes(Path.of(args[1]));
        var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(blob));
        if (!hash.equals("35da861b090c25df53ba7f258b1ea55b1ea36d0c9063d9495bc145ada945c90e"))
            throw new IllegalArgumentException("Expected the pinned Xiph weights_blob.bin");
        var weights = ByteBuffer.allocateDirect(blob.length).put(blob).rewind();
        for (int n : new int[]{160, 320, 480}) {
            for (String scene : List.of("quiet", "fan", "typing")) {
                String name = scene + "-" + n;
                var input = ByteBuffer.wrap(Files.readAllBytes(root.resolve(name + ".in")))
                    .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                if (input.remaining() != n * 400) throw new IllegalArgumentException(name);
                var frame = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder());
                var output = ByteBuffer.allocate(2 * n * 403).order(ByteOrder.LITTLE_ENDIAN);
                var processor = new CallSoundProcessor(true);
                var stream = new RnnoiseStream(weights);
                processor.initialize(n * 100, 1);
                processor.configure(new SoundChannel(NoiseLevel.RNNOISE, false), stream);
                long[] elapsed = new long[403];
                for (int i = 0; i < elapsed.length; ++i) {
                    for (int j = 0; j < n; ++j) frame.putFloat(j * 4, input.hasRemaining() ? input.get() : 0);
                    long start = System.nanoTime();
                    processor.process(n / 160, n, frame);
                    elapsed[i] = System.nanoTime() - start;
                    for (int j = 0; j < n; ++j) output.putShort((short)Math.round(frame.getFloat(j * 4)));
                }
                stream.retire();
                if (stream.getBudget().getFrames() != elapsed.length || stream.getBudget().getFailure() != null)
                    throw new IllegalStateException(name + " " + stream.getBudget().getFailure());
                Arrays.sort(elapsed);
                System.out.printf(Locale.ROOT, "%s p50=%.3f ms p95=%.3f ms max=%.3f ms%n",
                    name, elapsed[201] / 1e6, elapsed[382] / 1e6, elapsed[402] / 1e6);
                Files.write(root.resolve(name + ".out"), output.array());
            }
        }
    }
}
