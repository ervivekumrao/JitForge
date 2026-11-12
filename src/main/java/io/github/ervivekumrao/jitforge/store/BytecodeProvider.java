/*
 * JitForge - Enterprise Runtime Bytecode & JIT Compilation Engine
 *
 * Copyright (c) 2024-2026 Vivek Umrao
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.ervivekumrao.jitforge.store;

import java.util.Map;

/**
 * Contract for classloaders or components capable of providing in-memory bytecode buffers.
 * Eliminates circular dependency between bytecode storage and compilation engines.
 *
 * @author Vivek Umrao
 */
public interface BytecodeProvider {

    /**
     * Retrieves bytecode bytes for the specified class name, or null if not found.
     *
     * @param className fully qualified class name
     * @return raw bytecode bytes or null
     */
    byte[] getBytecode(String className);

    /**
     * Returns all class bytecodes held by this provider.
     *
     * @return map of class name to bytecode bytes
     */
    Map<String, byte[]> getAllBytecodes();
}
