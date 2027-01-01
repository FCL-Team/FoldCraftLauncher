import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.commons.GeneratorAdapter
import org.objectweb.asm.commons.Method
import org.objectweb.asm.tree.ClassNode
import java.util.zip.ZipFile

plugins {
    java
}

val lwjglVersions = arrayOf("3.3.3", "3.4.1")

subprojects {
    val opengl = file("libs/${projectDir.name}/lwjgl-opengl.jar")
    val output = layout.buildDirectory.dir("generated/lwjgl2")
    val legacyVertexPointers = tasks.register("legacyVertexPointers") {
        inputs.file(opengl)
        outputs.dir(output)
        doLast {
            // LWJGL2 ARB重载与GL20类型推断规则相同
            val path = "org/lwjgl/opengl/ARBVertexShader.class"
            val node = ClassNode()
            ZipFile(opengl).use { jar ->
                ClassReader(jar.getInputStream(jar.getEntry(path))).accept(node, 0)
            }
            val name = "glVertexAttribPointerARB"
            val gl20 = Type.getObjectType("org/lwjgl/opengl/GL20")
            for (desc in listOf("(IIZZILjava/nio/ShortBuffer;)V", "(IIZILjava/nio/FloatBuffer;)V")) {
                if (node.methods.any { it.name == name && it.desc == desc }) continue
                val access = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC
                GeneratorAdapter(access, Method(name, desc), null, null, node).apply {
                    loadArgs()
                    invokeStatic(gl20, Method("glVertexAttribPointer", desc))
                    returnValue()
                    endMethod()
                }
            }
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            node.accept(writer)
            val target = output.get().file(path).asFile
            target.parentFile.mkdirs()
            target.writeBytes(writer.toByteArray())
        }
    }
    tasks.withType<Jar>().matching { it.name == "jar" }.configureEach {
        from(legacyVertexPointers)
    }
}

tasks.register("buildLwjgl") {
    dependsOn(lwjglVersions.map { ":LWJGL:lwjgl-$it:jar" })
}