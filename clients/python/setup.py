from setuptools import setup, find_packages

setup(
    name="jitforge",
    version="1.0.0",
    author="Vivek Umrao",
    author_email="vivek@umrao.com",
    description="Python client SDK for JitForge in-memory runtime compilation and bytecode service",
    long_description=open("README.md").read() if __import__("os").path.exists("README.md") else "",
    long_description_content_type="text/markdown",
    url="https://github.com/ervivekumrao/JitForge",
    packages=find_packages(),
    classifiers=[
        "Programming Language :: Python :: 3",
        "License :: OSI Approved :: Apache Software License",
        "Operating System :: OS Independent",
    ],
    python_requires=">=3.8",
)
