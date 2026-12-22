package dev.stannismod.stellurgy.backwardCompat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.opengl.GL11;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.regex.Pattern;


/**
 * Wavefront Object importer
 * Based heavily off of the specifications found at http://en.wikipedia.org/wiki/Wavefront_.obj_file
 *
 * Every static field of this type is effectively final, process lifetime: built once at class initialisation.
 */
public class WavefrontObject {
    // Compiled patterns are immutable and built from literals only, so they are the same value in
    // every lifetime whenever this class happens to load. A Matcher is per-parse scratch and is
    // never kept: one shared between two parses would carry one model's match state into the other.
    private static final Pattern vertexPattern = Pattern.compile("(v( (\\-){0,1}\\d+(\\.\\d+)?){3,4} *\\n)|(v( (\\-){0,1}\\d+(\\.\\d+)?){3,4} *$)");
    private static final Pattern vertexNormalPattern = Pattern.compile("(vn( (\\-){0,1}\\d+(\\.\\d+)?){3,4} *\\n)|(vn( (\\-){0,1}\\d+(\\.\\d+)?){3,4} *$)");
    private static final Pattern textureCoordinatePattern = Pattern.compile("(vt( (\\-){0,1}\\d+\\.\\d+){2,3} *\\n)|(vt( (\\-){0,1}\\d+(\\.\\d+)?){2,3} *$)");
    private static final Pattern face_V_VT_VN_Pattern = Pattern.compile("(f( \\d+/\\d+/\\d+){3,4} *\\n)|(f( \\d+/\\d+/\\d+){3,4} *$)");
    private static final Pattern face_V_VT_Pattern = Pattern.compile("(f( \\d+/\\d+){3,4} *\\n)|(f( \\d+/\\d+){3,4} *$)");
    private static final Pattern face_V_VN_Pattern = Pattern.compile("(f( \\d+//\\d+){3,4} *\\n)|(f( \\d+//\\d+){3,4} *$)");
    private static final Pattern face_V_Pattern = Pattern.compile("(f( \\d+){3,4} *\\n)|(f( \\d+){3,4} *$)");
    private static final Pattern groupObjectPattern = Pattern.compile("([go]( [\\w\\d\\.]+) *\\n)|([go]( [\\w\\d\\.]+) *$)");

    public ArrayList<Vertex> vertices = new ArrayList<>();
    public ArrayList<Vertex> vertexNormals = new ArrayList<>();
    public ArrayList<TextureCoordinate> textureCoordinates = new ArrayList<>();
    public ArrayList<GroupObject> groupObjects = new ArrayList<>();
    private GroupObject currentGroupObject;
    private String fileName;

    public WavefrontObject(ResourceLocation resource) throws ModelFormatException {
        this.fileName = resource.toString();

        try {
            InputStream stream = openResourceStream(resource);
            if (stream == null) {
                throw new ModelFormatException("IO Exception reading model format", new FileNotFoundException(resource.toString()));
            }
            loadObjModel(stream);
        } catch (IOException e) {
            throw new ModelFormatException("IO Exception reading model format", e);
        }
    }

    private static InputStream openResourceStream(ResourceLocation resource) throws IOException {
        // Resource packs are honoured when a client resource manager exists; without LWJGL or a client
        // (headless unit tests, pre-client callers) the packaged classpath asset is the readable source.
        if (isLwjglPresent()) {
            InputStream fromClient = ClientResourceLookup.open(resource);
            if (fromClient != null) {
                return fromClient;
            }
        }
        return WavefrontObject.class.getClassLoader().getResourceAsStream(
                "assets/" + resource.getResourceDomain() + "/" + resource.getResourcePath());
    }

    private static boolean isLwjglPresent() {
        try {
            Class.forName("org.lwjgl.opengl.GL11", false, WavefrontObject.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /** Isolated so a headless JVM without LWJGL never loads or initialises {@link Minecraft}. */
    private static final class ClientResourceLookup {
        private ClientResourceLookup() {
        }

        static InputStream open(ResourceLocation resource) throws IOException {
            Minecraft minecraft = Minecraft.getMinecraft();
            if (minecraft != null && minecraft.getResourceManager() != null) {
                IResource resourceHandle = minecraft.getResourceManager().getResource(resource);
                if (resourceHandle != null) {
                    return resourceHandle.getInputStream();
                }
            }
            return null;
        }
    }

    /**
     * The model at {@code resource}, for a renderer that cannot draw without it: a model that does
     * not parse is a broken jar, so it fails here, naming the model, rather than at the first draw.
     */
    public static WavefrontObject required(ResourceLocation resource) {
        try {
            return new WavefrontObject(resource);
        } catch (ModelFormatException e) {
            throw new IllegalStateException("model " + resource + " cannot be loaded", e);
        }
    }

    public WavefrontObject(String filename, InputStream inputStream) throws ModelFormatException {
        this.fileName = filename;
        loadObjModel(inputStream);
    }

    /***
     * Verifies that the given line from the model file is a valid vertex
     * @param line the line being validated
     * @return true if the line is a valid vertex, false otherwise
     */
    private static boolean isValidVertexLine(String line) {
        return vertexPattern.matcher(line).matches();
    }

    /***
     * Verifies that the given line from the model file is a valid vertex normal
     * @param line the line being validated
     * @return true if the line is a valid vertex normal, false otherwise
     */
    private static boolean isValidVertexNormalLine(String line) {
        return vertexNormalPattern.matcher(line).matches();
    }

    /***
     * Verifies that the given line from the model file is a valid texture coordinate
     * @param line the line being validated
     * @return true if the line is a valid texture coordinate, false otherwise
     */
    private static boolean isValidTextureCoordinateLine(String line) {
        return textureCoordinatePattern.matcher(line).matches();
    }

    /***
     * Verifies that the given line from the model file is a valid face that is described by vertices, texture coordinates, and vertex normals
     * @param line the line being validated
     * @return true if the line is a valid face that matches the format "f v1/vt1/vn1 ..." (with a minimum of 3 points in the face, and a maximum of 4), false otherwise
     */
    private static boolean isValidFace_V_VT_VN_Line(String line) {
        return face_V_VT_VN_Pattern.matcher(line).matches();
    }

    /***
     * Verifies that the given line from the model file is a valid face that is described by vertices and texture coordinates
     * @param line the line being validated
     * @return true if the line is a valid face that matches the format "f v1/vt1 ..." (with a minimum of 3 points in the face, and a maximum of 4), false otherwise
     */
    private static boolean isValidFace_V_VT_Line(String line) {
        return face_V_VT_Pattern.matcher(line).matches();
    }

    /***
     * Verifies that the given line from the model file is a valid face that is described by vertices and vertex normals
     * @param line the line being validated
     * @return true if the line is a valid face that matches the format "f v1//vn1 ..." (with a minimum of 3 points in the face, and a maximum of 4), false otherwise
     */
    private static boolean isValidFace_V_VN_Line(String line) {
        return face_V_VN_Pattern.matcher(line).matches();
    }

    /***
     * Verifies that the given line from the model file is a valid face that is described by only vertices
     * @param line the line being validated
     * @return true if the line is a valid face that matches the format "f v1 ..." (with a minimum of 3 points in the face, and a maximum of 4), false otherwise
     */
    private static boolean isValidFace_V_Line(String line) {
        return face_V_Pattern.matcher(line).matches();
    }

    /***
     * Verifies that the given line from the model file is a valid face of any of the possible face formats
     * @param line the line being validated
     * @return true if the line is a valid face that matches any of the valid face formats, false otherwise
     */
    private static boolean isValidFaceLine(String line) {
        return isValidFace_V_VT_VN_Line(line) || isValidFace_V_VT_Line(line) || isValidFace_V_VN_Line(line) || isValidFace_V_Line(line);
    }

    /***
     * Verifies that the given line from the model file is a valid group (or object)
     * @param line the line being validated
     * @return true if the line is a valid group (or object), false otherwise
     */
    private static boolean isValidGroupObjectLine(String line) {
        return groupObjectPattern.matcher(line).matches();
    }

    private void loadObjModel(InputStream inputStream) throws ModelFormatException {
        BufferedReader reader = null;

        String currentLine;
        int lineCount = 0;

        try {
            reader = new BufferedReader(new InputStreamReader(inputStream));

            while ((currentLine = reader.readLine()) != null) {
                lineCount++;
                currentLine = currentLine.replaceAll("\\s+", " ").trim();

                if (currentLine.startsWith("v ")) {
                    Vertex vertex = parseVertex(currentLine, lineCount);
                    if (vertex != null) {
                        vertices.add(vertex);
                    }
                } else if (currentLine.startsWith("vn ")) {
                    Vertex vertex = parseVertexNormal(currentLine, lineCount);
                    if (vertex != null) {
                        vertexNormals.add(vertex);
                    }
                } else if (currentLine.startsWith("vt ")) {
                    TextureCoordinate textureCoordinate = parseTextureCoordinate(currentLine, lineCount);
                    if (textureCoordinate != null) {
                        textureCoordinates.add(textureCoordinate);
                    }
                } else if (currentLine.startsWith("f ")) {

                    if (currentGroupObject == null) {
                        currentGroupObject = new GroupObject("Default");
                    }

                    Face face = parseFace(currentLine, lineCount);

                    currentGroupObject.faces.add(face);
                } else if (currentLine.startsWith("g ") || currentLine.startsWith("o ")) {
                    GroupObject group = parseGroupObject(currentLine, lineCount);

                    if (group != null) {
                        if (currentGroupObject != null) {
                            addCompletedGroup(currentGroupObject);
                        }
                        currentGroupObject = group;
                    }
                }
            }

            if (currentGroupObject != null) {
                addCompletedGroup(currentGroupObject);
            }
        } catch (IOException e) {
            throw new ModelFormatException("IO Exception reading model format", e);
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (IOException e) {
                    // hush
                }
            }

            if (inputStream != null) {
                try {
                    inputStream.close();
                } catch (IOException e) {
                    // hush
                }
            }
        }
    }

    /**
     * A group's draw format comes from its faces, never from where {@code vt} lines happened to sit:
     * a {@code vt} block is a model-wide table that may be shared by textured and untextured groups alike.
     */
    private void addCompletedGroup(GroupObject group) {
        boolean anyTexturedFace = false;
        for (Face face : group.faces) {
            if (face.textureCoordinates != null && face.textureCoordinates.length > 0) {
                anyTexturedFace = true;
                break;
            }
        }
        if (anyTexturedFace) {
            group.drawMode = DefaultVertexFormats.POSITION_TEX_NORMAL;
            // Face emits texture coordinates per face when its array is non-empty; a mixed-UV group
            // declares one textured format, so its untextured faces carry (0,0) UVs to match the stride
            // instead of writing position+normal into a position+uv+normal buffer. No face is dropped.
            for (Face face : group.faces) {
                if (face.textureCoordinates == null || face.textureCoordinates.length == 0) {
                    face.textureCoordinates = defaultTextureCoordinates(face.vertices.length);
                }
            }
        } else {
            group.drawMode = DefaultVertexFormats.POSITION_NORMAL;
        }
        groupObjects.add(group);
    }

    private static TextureCoordinate[] defaultTextureCoordinates(int count) {
        TextureCoordinate[] coordinates = new TextureCoordinate[count];
        for (int i = 0; i < coordinates.length; i++) {
            coordinates[i] = new TextureCoordinate(0F, 0F);
        }
        return coordinates;
    }

    /**
     * Draws every group in its own primitive mode and vertex format. One shared {@code buffer.begin}
     * cannot serve groups with different formats, and the last parsed group says nothing about the
     * primitive mode or texture coordinates of the groups before it.
     */
    @SideOnly(Side.CLIENT)
    public void renderAll() {
        for (GroupObject groupObject : groupObjects) {
            groupObject.render();
        }
    }

    @SideOnly(Side.CLIENT)
    public void tessellateAll(BufferBuilder tessellator) {
        for (GroupObject groupObject : groupObjects) {
            groupObject.render(tessellator);
        }
    }

    @SideOnly(Side.CLIENT)
    public void renderOnly(String... groupNames) {
        for (GroupObject groupObject : groupObjects) {
            for (String groupName : groupNames) {
                if (groupName.equalsIgnoreCase(groupObject.name)) {
                    groupObject.render();
                }
            }
        }
    }

    @SideOnly(Side.CLIENT)
    public void tessellateOnly(BufferBuilder buffer, String... groupNames) {
        for (GroupObject groupObject : groupObjects) {
            for (String groupName : groupNames) {
                if (groupName.equalsIgnoreCase(groupObject.name)) {
                    groupObject.render(buffer);
                }
            }
        }
    }

    @SideOnly(Side.CLIENT)
    public void renderPart(String partName) {
        for (GroupObject groupObject : groupObjects) {
            if (partName.equalsIgnoreCase(groupObject.name)) {
                groupObject.render();
            }
        }
    }

    @SideOnly(Side.CLIENT)
    public void tessellatePart(BufferBuilder buffer, String partName) {
        for (GroupObject groupObject : groupObjects) {
            if (partName.equalsIgnoreCase(groupObject.name)) {
                groupObject.render(buffer);
            }
        }
    }

    @SideOnly(Side.CLIENT)
    public void renderAllExcept(String... excludedGroupNames) {
        for (GroupObject groupObject : groupObjects) {
            boolean skipPart = false;
            for (String excludedGroupName : excludedGroupNames) {
                if (excludedGroupName.equalsIgnoreCase(groupObject.name)) {
                    skipPart = true;
                    break;
                }
            }
            if (!skipPart) {
                groupObject.render();
            }
        }
    }

    @SideOnly(Side.CLIENT)
    public void tessellateAllExcept(BufferBuilder buffer, String... excludedGroupNames) {
        boolean exclude;
        for (GroupObject groupObject : groupObjects) {
            exclude = false;
            for (String excludedGroupName : excludedGroupNames) {
                if (excludedGroupName.equalsIgnoreCase(groupObject.name)) {
                    exclude = true;
                    break;
                }
            }
            if (!exclude) {
                groupObject.render(buffer);
            }
        }
    }

    private Vertex parseVertex(String line, int lineCount) throws ModelFormatException {
        if (isValidVertexLine(line)) {
            line = line.substring(line.indexOf(" ") + 1);
            String[] tokens = line.split(" ");

            try {
                if (tokens.length == 2) {
                    return new Vertex(Float.parseFloat(tokens[0]), Float.parseFloat(tokens[1]));
                } else if (tokens.length == 3) {
                    return new Vertex(Float.parseFloat(tokens[0]), Float.parseFloat(tokens[1]), Float.parseFloat(tokens[2]));
                }
            } catch (NumberFormatException e) {
                throw new ModelFormatException(String.format("Number formatting error at line %d", lineCount), e);
            }
        } else {
            throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Incorrect format");
        }

        return null;
    }

    private Vertex parseVertexNormal(String line, int lineCount) throws ModelFormatException {
        if (isValidVertexNormalLine(line)) {
            line = line.substring(line.indexOf(" ") + 1);
            String[] tokens = line.split(" ");

            try {
                if (tokens.length == 3)
                    return new Vertex(Float.parseFloat(tokens[0]), Float.parseFloat(tokens[1]), Float.parseFloat(tokens[2]));
            } catch (NumberFormatException e) {
                throw new ModelFormatException(String.format("Number formatting error at line %d", lineCount), e);
            }
        } else {
            throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Incorrect format");
        }

        return null;
    }

    private TextureCoordinate parseTextureCoordinate(String line, int lineCount) throws ModelFormatException {
        if (isValidTextureCoordinateLine(line)) {
            line = line.substring(line.indexOf(" ") + 1);
            String[] tokens = line.split(" ");

            try {
                if (tokens.length == 2)
                    return new TextureCoordinate(Float.parseFloat(tokens[0]), 1 - Float.parseFloat(tokens[1]));
                else if (tokens.length == 3)
                    return new TextureCoordinate(Float.parseFloat(tokens[0]), 1 - Float.parseFloat(tokens[1]), Float.parseFloat(tokens[2]));
            } catch (NumberFormatException e) {
                throw new ModelFormatException(String.format("Number formatting error at line %d", lineCount), e);
            }
        } else {
            throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Incorrect format");
        }

        return null;
    }

    private Face parseFace(String line, int lineCount) throws ModelFormatException {
        Face face;

        if (isValidFaceLine(line)) {
            face = new Face();

            String trimmedLine = line.substring(line.indexOf(" ") + 1);
            String[] tokens = trimmedLine.split(" ");
            String[] subTokens;

            if (tokens.length == 3) {
                if (currentGroupObject.glDrawingMode == -1) {
                    currentGroupObject.glDrawingMode = GL11.GL_TRIANGLES;
                } else if (currentGroupObject.glDrawingMode != GL11.GL_TRIANGLES) {
                    throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Invalid number of points for face (expected 4, found " + tokens.length + ")");
                }
            } else if (tokens.length == 4) {
                if (currentGroupObject.glDrawingMode == -1) {
                    currentGroupObject.glDrawingMode = GL11.GL_QUADS;
                } else if (currentGroupObject.glDrawingMode != GL11.GL_QUADS) {
                    throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Invalid number of points for face (expected 3, found " + tokens.length + ")");
                }
            }

            try {
                // f v1/vt1/vn1 v2/vt2/vn2 v3/vt3/vn3 ...
                if (isValidFace_V_VT_VN_Line(line)) {
                    face.vertices = new Vertex[tokens.length];
                    face.textureCoordinates = new TextureCoordinate[tokens.length];
                    face.vertexNormals = new Vertex[tokens.length];

                    for (int i = 0; i < tokens.length; ++i) {
                        subTokens = tokens[i].split("/");

                        face.vertices[i] = vertices.get(Integer.parseInt(subTokens[0]) - 1);
                        face.textureCoordinates[i] = textureCoordinates.get(Integer.parseInt(subTokens[1]) - 1);
                        face.vertexNormals[i] = vertexNormals.get(Integer.parseInt(subTokens[2]) - 1);
                    }

                    face.faceNormal = face.calculateFaceNormal();
                }
                // f v1/vt1 v2/vt2 v3/vt3 ...
                else if (isValidFace_V_VT_Line(line)) {
                    face.vertices = new Vertex[tokens.length];
                    face.textureCoordinates = new TextureCoordinate[tokens.length];

                    for (int i = 0; i < tokens.length; ++i) {
                        subTokens = tokens[i].split("/");

                        face.vertices[i] = vertices.get(Integer.parseInt(subTokens[0]) - 1);
                        face.textureCoordinates[i] = textureCoordinates.get(Integer.parseInt(subTokens[1]) - 1);
                    }

                    face.faceNormal = face.calculateFaceNormal();
                }
                // f v1//vn1 v2//vn2 v3//vn3 ...
                else if (isValidFace_V_VN_Line(line)) {
                    face.vertices = new Vertex[tokens.length];
                    face.vertexNormals = new Vertex[tokens.length];

                    for (int i = 0; i < tokens.length; ++i) {
                        subTokens = tokens[i].split("//");

                        face.vertices[i] = vertices.get(Integer.parseInt(subTokens[0]) - 1);
                        face.vertexNormals[i] = vertexNormals.get(Integer.parseInt(subTokens[1]) - 1);
                    }

                    face.faceNormal = face.calculateFaceNormal();
                }
                // f v1 v2 v3 ...
                else if (isValidFace_V_Line(line)) {
                    face.vertices = new Vertex[tokens.length];

                    for (int i = 0; i < tokens.length; ++i) {
                        face.vertices[i] = vertices.get(Integer.parseInt(tokens[i]) - 1);
                    }

                    face.faceNormal = face.calculateFaceNormal();
                } else {
                    throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Incorrect format");
                }
            } catch (NumberFormatException | IndexOutOfBoundsException e) {
                throw faceIndexError(line, lineCount, e);
            }
        } else {
            throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Incorrect format");
        }

        return face;
    }

    /**
     * ModelFormatException has no (String, Throwable) overload, and its cause must still carry the
     * underlying index or number failure for callers inspecting the exception chain.
     */
    private ModelFormatException faceIndexError(String line, int lineCount, RuntimeException cause) {
        String lineLabel = "line " + lineCount;
        ModelFormatException failure = new ModelFormatException("Error parsing entry ('" + line + "'" + ", "
                + lineLabel + ") in file '" + fileName + "' - Invalid face index: " + cause.getMessage());
        failure.initCause(cause);
        return failure;
    }

    private GroupObject parseGroupObject(String line, int lineCount) throws ModelFormatException {
        GroupObject group = null;

        if (isValidGroupObjectLine(line)) {
            String trimmedLine = line.substring(line.indexOf(" ") + 1);

            if (trimmedLine.length() > 0) {
                group = new GroupObject(trimmedLine);
            }
        } else {
            throw new ModelFormatException("Error parsing entry ('" + line + "'" + ", line " + lineCount + ") in file '" + fileName + "' - Incorrect format");
        }

        return group;
    }

    public String getType() {
        return "obj";
    }
}
