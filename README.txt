Rclient.v1 - Fabric 1.21.1

1. Put your logo PNG at:
   src/main/resources/assets/rclientv1/textures/gui/rclient_logo.png

2. Upload this folder to GitHub. The workflow in .github/workflows/main.yml
   builds rclientv1-1.0.0.jar and puts it under Actions -> Artifacts -> rclientv1-jar.

3. Or build locally:
   gradlew.bat build   (use Java 21)
   -> build/libs/rclientv1-1.0.0.jar