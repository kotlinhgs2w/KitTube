import com.jcraft.jzlib.Deflater;
import com.jcraft.jzlib.JZlib;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

/** Every N.in of a folder, deflated raw into N.out with JZlib: the same bytes on any machine. */
public final class Deflate {

    public static void main(String[] args) {
        File[] inputs = new File(args[0]).listFiles((folder, name) -> name.endsWith(".in"));
        java.util.Arrays.stream(inputs).parallel().forEach(input -> {
            try {
                byte[] plain = Files.readAllBytes(input.toPath());
                Deflater deflater = new Deflater(6, true);
                deflater.setInput(plain, 0, plain.length, false);
                ByteArrayOutputStream packed = new ByteArrayOutputStream();
                byte[] room = new byte[1 << 16];
                int state;
                do {
                    deflater.setOutput(room, 0, room.length);
                    state = deflater.deflate(JZlib.Z_FINISH);
                    if (state != JZlib.Z_OK && state != JZlib.Z_STREAM_END) {
                        throw new IllegalStateException("deflate: " + state);
                    }
                    packed.write(room, 0, room.length - deflater.avail_out);
                } while (state != JZlib.Z_STREAM_END);
                String path = input.getPath();
                Files.write(new File(path.substring(0, path.length() - 3) + ".out").toPath(), packed.toByteArray());
            } catch (java.io.IOException broken) {
                throw new java.io.UncheckedIOException(broken);
            }
        });
    }
}
