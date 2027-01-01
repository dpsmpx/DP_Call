// SPDX-License-Identifier: GPL-3.0-only
// Host-only probe for the actual Kotlin callback and JNI library, without Android or a network.
import com.dpsmpx.dpcall.webrtc.*;
import com.dpsmpx.dpcall.telephony.SimFrames;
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

        // SIM Maximum, both channels in the same 20 ms packet, including leveling.
        var dir = Files.createDirectory(root.resolve("rnnoise-v1"));
        Files.write(dir.resolve("0b50c45.bin"), blob);
        var sound = CallSound.Companion.getMAXIMUM();
        var model = NeuralSession.Companion.open(new RnnoiseWeights(root.toFile()), sound);
        var frames = new SimFrames(sound, model);
        var packet = frames.getPacket();
        var rx = Arrays.copyOf(Files.readAllBytes(root.resolve("fan-160.in")), 202 * 640);
        var tx = Arrays.copyOf(Files.readAllBytes(root.resolve("typing-160.in")), 202 * 640);
        try {
            for (int i = 0; i < 202; ++i) {
                packet[0] = 3;
                System.arraycopy(rx, i * 640, packet, 1, 640);
                System.arraycopy(tx, i * 640, packet, 641, 640);
                if (frames.process() != null) throw new IllegalStateException("SIM processing failed");
                System.arraycopy(packet, 1, rx, i * 640, 640);
                System.arraycopy(packet, 641, tx, i * 640, 640);
            }
            Files.write(root.resolve("fan-sim.out"), rx);
            Files.write(root.resolve("typing-sim.out"), tx);
        } finally {
            frames.clear();
        }

        var driver = root.resolve("sim-driver").toAbsolutePath();
        if (Files.exists(driver)) {
            var duplex = new SimFrames(sound, NeuralSession.Companion.open(new RnnoiseWeights(root.toFile()), sound));
            var process = new ProcessBuilder(driver.toString()).directory(root.toFile())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try (var source = new java.io.DataInputStream(process.getInputStream());
                 var sink = process.getOutputStream()) {
                if (source.readUnsignedByte() != 'D' || source.readUnsignedByte() != duplex.getMask())
                    throw new IllegalStateException("Unexpected capabilities");
                sink.write(duplex.getMask());
                sink.flush();
                for (int i = 0; i < 202; ++i) {
                    source.readFully(duplex.getPacket());
                    if (duplex.process() != null) throw new IllegalStateException("SIM frame rejected");
                    sink.write(duplex.getPacket());
                    sink.flush();
                }
                if (process.waitFor() != 0) throw new IllegalStateException("SIM adapter mismatch");
            } finally {
                duplex.clear();
                process.destroyForcibly();
            }
        }
    }
}
