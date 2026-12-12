package service;

import dao.UserDAO;
import model.User;

public class SessionUserService {
  private final UserDAO users = new UserDAO();

  public User refresh(User sessionUser) {
    if (sessionUser == null) return null;
    User current = users.findActiveById(sessionUser.getId());
    if (current == null || current.getCredentialVersion() != sessionUser.getCredentialVersion()) return null;
    return current;
  }
}
