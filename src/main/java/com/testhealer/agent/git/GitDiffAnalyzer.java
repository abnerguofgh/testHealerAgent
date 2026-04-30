package com.testhealer.agent.git;

import com.testhealer.agent.model.ChangeAnalysis;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Git Diff 分析器
 * 用于解析 Git 变更集，提取代码变更信息
 */
@Slf4j
@Component
public class GitDiffAnalyzer {
    
    /**
     * 分析指定 commit 的变更
     *
     * @param repoPath Git 仓库路径
     * @param commitHash Commit hash
     * @return 变更分析结果列表
     */
    public List<ChangeAnalysis> analyzeCommit(String repoPath, String commitHash) {
        log.info("开始分析 commit: {} 在仓库: {}", commitHash, repoPath);
        
        try (Git git = Git.open(Paths.get(repoPath).toFile())) {
            Repository repository = git.getRepository();
            ObjectId commitId = repository.resolve(commitHash);
            
            if (commitId == null) {
                throw new IllegalArgumentException("Invalid commit hash: " + commitHash);
            }
            
            RevWalk revWalk = new RevWalk(repository);
            RevCommit commit = revWalk.parseCommit(commitId);
            RevTree tree = commit.getTree();
            
            // 获取父提交
            AbstractTreeIterator oldTreeParser = prepareTreeParser(repository, commit.getParent(0).getId());
            AbstractTreeIterator newTreeParser = prepareTreeParser(repository, tree.getId());
            
            // 获取 diff
            List<DiffEntry> diffs = git.diff()
                    .setOldTree(oldTreeParser)
                    .setNewTree(newTreeParser)
                    .call();
            
            List<ChangeAnalysis> changeAnalyses = new ArrayList<>();
            
            for (DiffEntry diff : diffs) {
                if (isJavaFile(diff.getNewPath()) || isJavaFile(diff.getOldPath())) {
                    ChangeAnalysis analysis = analyzeDiff(repository, diff, commitHash);
                    if (analysis != null) {
                        changeAnalyses.add(analysis);
                    }
                }
            }
            
            revWalk.close();
            log.info("分析完成，共发现 {} 个文件的变更", changeAnalyses.size());
            
            return changeAnalyses;
            
        } catch (Exception e) {
            log.error("分析 commit 失败", e);
            throw new RuntimeException("Failed to analyze commit: " + commitHash, e);
        }
    }
    
    /**
     * 分析工作区与 HEAD 的差异
     *
     * @param repoPath Git 仓库路径
     * @return 变更分析结果列表
     */
    public List<ChangeAnalysis> analyzeWorkingTreeChanges(String repoPath) {
        log.info("开始分析工作区变更在仓库: {}", repoPath);
        
        try (Git git = Git.open(Paths.get(repoPath).toFile())) {
            Repository repository = git.getRepository();
            
            // 获取 HEAD
            ObjectId headId = repository.resolve("HEAD");
            if (headId == null) {
                throw new IllegalStateException("No commits in repository");
            }
            
            RevWalk revWalk = new RevWalk(repository);
            RevCommit headCommit = revWalk.parseCommit(headId);
            RevTree headTree = headCommit.getTree();
            
            // 准备树解析器
            AbstractTreeIterator oldTreeParser = prepareTreeParser(repository, headTree.getId());
            AbstractTreeIterator newTreeParser = prepareWorkingTreeParser(repository);
            
            // 获取 diff
            List<DiffEntry> diffs = git.diff()
                    .setOldTree(oldTreeParser)
                    .setNewTree(newTreeParser)
                    .call();
            
            List<ChangeAnalysis> changeAnalyses = new ArrayList<>();
            
            for (DiffEntry diff : diffs) {
                if (isJavaFile(diff.getNewPath()) || isJavaFile(diff.getOldPath())) {
                    ChangeAnalysis analysis = analyzeDiff(repository, diff, "WORKING_TREE");
                    if (analysis != null) {
                        changeAnalyses.add(analysis);
                    }
                }
            }
            
            revWalk.close();
            log.info("工作区分析完成，共发现 {} 个文件的变更", changeAnalyses.size());
            
            return changeAnalyses;
            
        } catch (Exception e) {
            log.error("分析工作区变更失败", e);
            throw new RuntimeException("Failed to analyze working tree changes", e);
        }
    }
    
    /**
     * 分析单个 diff 条目
     */
    private ChangeAnalysis analyzeDiff(Repository repository, DiffEntry diff, String commitHash) {
        try {
            String filePath = diff.getChangeType() == DiffEntry.ChangeType.DELETE 
                    ? diff.getOldPath() 
                    : diff.getNewPath();
            
            if (!isJavaFile(filePath)) {
                return null;
            }
            
            // 提取类名
            String className = extractClassName(filePath);
            
            // 获取变更内容
            String diffContent = getDiffContent(repository, diff);
            
            // TODO: 这里需要更复杂的 AST 分析来提取方法级别的变更
            // 目前返回基础信息，后续由 ChangeAnalyzer 进行详细分析
            
            return ChangeAnalysis.builder()
                    .className(className)
                    .filePath(filePath)
                    .commitHash(commitHash)
                    .build();
                    
        } catch (Exception e) {
            log.error("分析 diff 失败: {}", diff.getNewPath(), e);
            return null;
        }
    }
    
    /**
     * 获取 diff 内容
     */
    private String getDiffContent(Repository repository, DiffEntry diff) {
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
             DiffFormatter formatter = new DiffFormatter(outputStream)) {
            
            formatter.setRepository(repository);
            formatter.format(diff);
            
            return outputStream.toString("UTF-8");
            
        } catch (Exception e) {
            log.error("获取 diff 内容失败", e);
            return "";
        }
    }
    
    /**
     * 准备树解析器
     */
    private AbstractTreeIterator prepareTreeParser(Repository repository, ObjectId objectId) {
        try (RevWalk walk = new RevWalk(repository)) {
            RevCommit commit = walk.parseCommit(objectId);
            RevTree tree = commit.getTree();
            
            CanonicalTreeParser treeParser = new CanonicalTreeParser();
            try (ObjectReader reader = repository.newObjectReader()) {
                treeParser.reset(reader, tree.getId());
            }
            
            walk.dispose();
            return treeParser;
        } catch (Exception e) {
            throw new RuntimeException("Failed to prepare tree parser", e);
        }
    }
    
    /**
     * 准备工作区树解析器
     */
    private AbstractTreeIterator prepareWorkingTreeParser(Repository repository) {
        try {
            CanonicalTreeParser treeParser = new CanonicalTreeParser();
            treeParser.reset(repository.newObjectReader(), repository.resolve("HEAD^{tree}"));
            return treeParser;
        } catch (Exception e) {
            throw new RuntimeException("Failed to prepare working tree parser", e);
        }
    }
    
    /**
     * 判断是否为 Java 文件
     */
    private boolean isJavaFile(String path) {
        return path != null && path.endsWith(".java");
    }
    
    /**
     * 从文件路径提取类名
     */
    private String extractClassName(String filePath) {
        if (filePath == null) {
            return null;
        }
        
        // 移除 .java 后缀
        String fileName = Paths.get(filePath).getFileName().toString();
        if (fileName.endsWith(".java")) {
            return fileName.substring(0, fileName.length() - 5);
        }
        
        return fileName;
    }
}
