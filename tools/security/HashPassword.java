/** Prints DirectoryDefault.hashPassword(login, password) for each pair of arguments: the form the EBX directory stores. */
public class HashPassword
{
	public static void main(final String[] pArgs)
	{
		for (int i = 0; i + 1 < pArgs.length; i += 2)
			System.out.println(com.orchestranetworks.service.directory.DirectoryDefault.hashPassword(pArgs[i], pArgs[i + 1]));
	}
}
